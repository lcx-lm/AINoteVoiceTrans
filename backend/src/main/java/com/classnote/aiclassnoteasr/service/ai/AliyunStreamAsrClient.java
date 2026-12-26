package com.classnote.aiclassnoteasr.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

/**
 * 阿里云 DashScope 实时语音识别（paraformer-realtime）WebSocket 客户端。
 * 音频以 16kHz 单声道 PCM16 二进制帧发送，服务端返回逐词中间结果与句末最终结果。
 */
public class AliyunStreamAsrClient {

    public interface Listener {
        void onPartial(String text);

        void onFinal(String text);

        void onError(String message);

        void onDone();
    }

    private static final Logger log = LoggerFactory.getLogger(AliyunStreamAsrClient.class);

    private final ObjectMapper objectMapper;
    private final Listener listener;
    private final String taskId = UUID.randomUUID().toString().replace("-", "");
    private final Deque<byte[]> pendingAudio = new ArrayDeque<>();
    private final Deque<String> pendingText = new ArrayDeque<>();
    private final Object lock = new Object();

    private WebSocket webSocket;
    private volatile boolean started;
    private volatile boolean closed;
    private volatile boolean finishRequested;
    private boolean sending;
    private String lastPartial = "";
    private StringBuilder textBuffer = new StringBuilder();

    public AliyunStreamAsrClient(String endpoint, String apiKey, String model, String language,
                                 ObjectMapper objectMapper, Listener listener) {
        this.objectMapper = objectMapper;
        this.listener = listener;
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        try {
            client.newWebSocketBuilder()
                    .header("Authorization", "bearer " + apiKey)
                    .header("X-DashScope-DataInspection", "enable")
                    .connectTimeout(Duration.ofSeconds(10))
                    .buildAsync(URI.create(endpoint), new WebSocket.Listener() {
                        @Override
                        public void onOpen(WebSocket ws) {
                            webSocket = ws;
                            ws.request(1);
                            sendRunTask(model, language);
                        }

                        @Override
                        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                            textBuffer.append(data);
                            if (last) {
                                String raw = textBuffer.toString();
                                textBuffer = new StringBuilder();
                                handleMessage(raw);
                            }
                            ws.request(1);
                            return null;
                        }

                        @Override
                        public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
                            byte[] bytes = new byte[data.remaining()];
                            data.get(bytes);
                            textBuffer.append(new String(bytes, StandardCharsets.UTF_8));
                            if (last) {
                                String raw = textBuffer.toString();
                                textBuffer = new StringBuilder();
                                handleMessage(raw);
                            }
                            ws.request(1);
                            return null;
                        }

                        @Override
                        public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
                            closed = true;
                            if (!finishRequested) {
                                notifyError("实时识别连接已关闭（" + statusCode + "）");
                            }
                            return null;
                        }

                        @Override
                        public void onError(WebSocket ws, Throwable error) {
                            closed = true;
                            if (!finishRequested) {
                                notifyError("实时识别连接失败：" + (error.getMessage() == null
                                        ? "网络异常" : error.getMessage()));
                            }
                        }
                    })
                    .exceptionally(e -> {
                        closed = true;
                        notifyError("无法连接阿里云实时识别服务：" + rootMessage(e));
                        return null;
                    });
        } catch (RuntimeException e) {
            closed = true;
            notifyError("无法连接阿里云实时识别服务：" + rootMessage(e));
        }
    }

    public void sendAudio(byte[] pcm) {
        if (closed || pcm == null || pcm.length == 0) {
            return;
        }
        synchronized (lock) {
            if (!started) {
                if (pendingAudio.size() >= 300) {
                    pendingAudio.pollFirst();
                }
                pendingAudio.addLast(Arrays.copyOf(pcm, pcm.length));
                return;
            }
        }
        sendBinary(pcm);
    }

    public void finish() {
        if (closed) {
            return;
        }
        finishRequested = true;
        synchronized (lock) {
            if (!started) {
                return;
            }
            if (sending) {
                pendingText.addLast(buildFinishTask());
                return;
            }
            sending = true;
        }
        sendText(buildFinishTask());
    }

    public void close() {
        closed = true;
        finishRequested = true;
        WebSocket ws = webSocket;
        if (ws != null) {
            try {
                ws.sendClose(WebSocket.NORMAL_CLOSURE, "stop").orTimeout(1, TimeUnit.SECONDS);
            } catch (RuntimeException ignored) {
            }
            try {
                ws.abort();
            } catch (RuntimeException ignored) {
            }
        }
    }

    private void sendRunTask(String model, String language) {
        try {
            ObjectNode root = objectMapper.createObjectNode();
            ObjectNode header = root.putObject("header");
            header.put("action", "run-task");
            header.put("task_id", taskId);
            header.put("streaming", "duplex");
            ObjectNode payload = root.putObject("payload");
            payload.put("task_group", "audio");
            payload.put("task", "asr");
            payload.put("function", "recognition");
            payload.put("model", model);
            ObjectNode parameters = payload.putObject("parameters");
            parameters.put("format", "pcm");
            parameters.put("sample_rate", 16000);
            parameters.put("enable_punctuation_prediction", true);
            parameters.put("enable_inverse_text_normalization", true);
            if (language != null && !language.isBlank()) {
                ArrayNode hints = parameters.putArray("language_hints");
                hints.add(language);
            }
            payload.putObject("input");
            sendText(objectMapper.writeValueAsString(root));
        } catch (Exception e) {
            notifyError("构造实时识别请求失败：" + e.getMessage());
        }
    }

    private String buildFinishTask() {
        try {
            ObjectNode root = objectMapper.createObjectNode();
            ObjectNode header = root.putObject("header");
            header.put("action", "finish-task");
            header.put("task_id", taskId);
            header.put("streaming", "duplex");
            root.putObject("payload").putObject("input");
            return objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            return "{\"header\":{\"action\":\"finish-task\",\"task_id\":\"" + taskId
                    + "\",\"streaming\":\"duplex\"},\"payload\":{\"input\":{}}}";
        }
    }

    private void sendText(String text) {
        WebSocket ws = webSocket;
        if (ws == null || closed) {
            return;
        }
        try {
            ws.sendText(text, true);
        } catch (RuntimeException e) {
            log.debug("发送实时识别控制消息失败: {}", e.getMessage());
        }
    }

    private void sendBinary(byte[] pcm) {
        synchronized (lock) {
            if (!started || closed) {
                return;
            }
            if (sending) {
                pendingAudio.addLast(pcm);
                return;
            }
            sending = true;
        }
        pumpBinary(pcm);
    }

    private void pumpBinary(byte[] pcm) {
        WebSocket ws = webSocket;
        if (ws == null || closed) {
            synchronized (lock) {
                sending = false;
            }
            return;
        }
        try {
            ws.sendBinary(ByteBuffer.wrap(pcm), true).whenComplete((r, err) -> {
                if (err != null) {
                    notifyError("发送实时音频失败：" + err.getMessage());
                    return;
                }
                drainNext();
            });
        } catch (RuntimeException e) {
            notifyError("发送实时音频失败：" + e.getMessage());
        }
    }

    private void drainNext() {
        byte[] next = null;
        String control = null;
        synchronized (lock) {
            if (!pendingAudio.isEmpty()) {
                next = pendingAudio.pollFirst();
            } else if (!pendingText.isEmpty()) {
                control = pendingText.pollFirst();
            } else {
                sending = false;
            }
        }
        if (next != null) {
            pumpBinary(next);
        } else if (control != null) {
            WebSocket ws = webSocket;
            synchronized (lock) {
                sending = false;
            }
            if (ws != null && !closed) {
                sendText(control);
            }
        }
    }

    private void handleMessage(String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        try {
            JsonNode root = objectMapper.readTree(raw);
            JsonNode header = root.path("header");
            String event = header.path("event").asText("");
            switch (event) {
                case "task-started" -> onTaskStarted();
                case "result-generated" -> onResultGenerated(root.path("payload"));
                case "task-finished" -> onTaskFinished();
                case "task-failed" -> {
                    String message = header.path("error_message").asText("实时识别任务失败");
                    notifyError(message);
                    listener.onDone();
                }
                default -> {
                }
            }
        } catch (Exception e) {
            log.debug("解析阿里云实时识别消息失败: {}", e.getMessage());
        }
    }

    private void onTaskStarted() {
        synchronized (lock) {
            started = true;
            sending = true;
        }
        byte[] first = null;
        synchronized (lock) {
            if (!pendingAudio.isEmpty()) {
                first = pendingAudio.pollFirst();
            } else {
                sending = false;
            }
        }
        if (first != null) {
            pumpBinary(first);
        }
    }

    private void onResultGenerated(JsonNode payload) {
        JsonNode output = payload.path("output");
        JsonNode sentence = output.path("sentence");
        if (sentence.isObject()) {
            handleSentence(sentence);
            return;
        }
        JsonNode sentences = output.path("sentences");
        if (sentences.isArray()) {
            for (JsonNode item : sentences) {
                handleSentence(item);
            }
        }
    }

    private void handleSentence(JsonNode sentence) {
        String text = sentence.path("text").asText("").trim();
        boolean sentenceEnd = sentence.path("sentence_end").asBoolean(false)
                || sentence.path("end_time").asLong(0) > 0 && sentence.path("sentence_end").asBoolean(false);
        if (text.isEmpty()) {
            return;
        }
        if (sentenceEnd) {
            lastPartial = "";
            listener.onFinal(text);
        } else if (!text.equals(lastPartial)) {
            lastPartial = text;
            listener.onPartial(text);
        }
    }

    private void onTaskFinished() {
        String remaining = lastPartial;
        lastPartial = "";
        if (!remaining.isEmpty() && !closed) {
            listener.onFinal(remaining);
        }
        listener.onDone();
    }

    private void notifyError(String message) {
        if (closed && finishRequested) {
            return;
        }
        listener.onError(message);
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }
}
