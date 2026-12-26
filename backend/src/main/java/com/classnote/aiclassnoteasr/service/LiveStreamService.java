package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.config.AiProperties;
import com.classnote.aiclassnoteasr.service.ai.AliyunStreamAsrClient;
import com.classnote.aiclassnoteasr.service.ai.AsrClient;
import com.classnote.aiclassnoteasr.service.ai.AsrResult;
import com.classnote.aiclassnoteasr.service.ai.LlmClient;
import com.classnote.aiclassnoteasr.service.ai.LlmConfig;
import com.classnote.aiclassnoteasr.service.ai.LlmResult;
import com.classnote.aiclassnoteasr.service.ai.UserAiConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class LiveStreamService {

    private static final Logger log = LoggerFactory.getLogger(LiveStreamService.class);
    private static final int SAMPLE_RATE = 16000;
    private static final int BYTES_PER_SECOND = SAMPLE_RATE * 2;
    private static final int MIN_PARTIAL_BYTES = BYTES_PER_SECOND / 2;
    private static final int MAX_UTTERANCE_BYTES = BYTES_PER_SECOND * 15;
    private static final long SILENCE_MS = 900L;
    private static final double VOICE_RMS_THRESHOLD = 180.0;
    private static final String TRANSLATE_OFF = "off";
    private static final String TRANSLATE_EN_TO_ZH = "en_to_zh";
    private static final String TRANSLATE_ZH_TO_EN = "zh_to_en";

    private final AsrClient asrClient;
    private final LlmClient llmClient;
    private final UserAiConfigService userAiConfigService;
    private final AiProperties aiProperties;
    private final ObjectMapper objectMapper;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4, r -> {
        Thread t = new Thread(r, "live-asr");
        t.setDaemon(true);
        return t;
    });

    public LiveStreamService(AsrClient asrClient, LlmClient llmClient,
                             UserAiConfigService userAiConfigService,
                             AiProperties aiProperties, ObjectMapper objectMapper) {
        this.asrClient = asrClient;
        this.llmClient = llmClient;
        this.userAiConfigService = userAiConfigService;
        this.aiProperties = aiProperties;
        this.objectMapper = objectMapper;
    }

    public void open(WebSocketSession ws, String userId, boolean translate, String translateMode) {
        String mode = normalizeTranslateMode(translateMode);
        if (mode.isEmpty()) {
            mode = translate ? TRANSLATE_EN_TO_ZH : TRANSLATE_OFF;
        }
        LlmConfig llmConfig = null;
        try {
            llmConfig = userAiConfigService.resolve(userId);
        } catch (Exception ignored) {
            // 翻译失败不影响实时转写本身
        }
        Session session = new Session(ws, userId, mode, llmConfig);
        sessions.put(ws.getId(), session);
        if (useAliyunStream()) {
            session.startAliyun();
        } else {
            session.future = scheduler.scheduleAtFixedRate(session::tick, 1000, 900, TimeUnit.MILLISECONDS);
        }
    }

    private static String normalizeTranslateMode(String mode) {
        if (mode == null) {
            return "";
        }
        String value = mode.trim().toLowerCase();
        if ("en_to_zh".equals(value) || "zh_to_en".equals(value) || "off".equals(value)) {
            return value;
        }
        return "";
    }

    private boolean useAliyunStream() {
        AiProperties.Asr asr = aiProperties.getAsr();
        String provider = asr.getStreamProvider() == null ? "" : asr.getStreamProvider().trim();
        String key = asr.getStreamApiKey() == null ? "" : asr.getStreamApiKey().trim();
        return "aliyun".equalsIgnoreCase(provider)
                && !key.isEmpty()
                && !key.toUpperCase().startsWith("CHANGE_ME")
                && asr.getStreamEndpoint() != null && !asr.getStreamEndpoint().isBlank();
    }

    public void appendAudio(String id, byte[] pcm) {
        Session session = sessions.get(id);
        if (session != null) {
            session.append(pcm);
        }
    }

    public void handleControl(String id, String payload) {
        Session session = sessions.get(id);
        if (session == null) {
            return;
        }
        try {
            JsonNode node = objectMapper.readTree(payload);
            String type = node.path("type").asText("");
            if ("set_translate_mode".equals(type)) {
                String mode = normalizeTranslateMode(node.path("translateMode").asText(""));
                if (!mode.isEmpty()) {
                    session.translateMode = mode;
                }
            } else if ("translate_mode".equals(type)) {
                String mode = normalizeTranslateMode(node.path("mode").asText(""));
                if (!mode.isEmpty()) {
                    session.translateMode = mode;
                }
            } else if ("translate".equals(type)) {
                session.translateMode = node.path("value").asBoolean(false)
                        ? TRANSLATE_EN_TO_ZH : TRANSLATE_OFF;
            } else if ("finish".equals(type)) {
                scheduler.submit(session::finish);
            }
        } catch (Exception e) {
            log.debug("忽略无法解析的实时转写控制消息");
        }
    }

    public void close(String id) {
        Session session = sessions.remove(id);
        if (session != null) {
            session.shutdown();
        }
    }

    private final class Session {
        private final WebSocketSession ws;
        private final String userId;
        private volatile LlmConfig llmConfig;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private volatile String translateMode;
        private final AtomicBoolean busy = new AtomicBoolean(false);
        private volatile long lastVoiceAt;
        private volatile boolean hasVoice;
        private volatile boolean closed;
        private volatile boolean finishing;
        private ScheduledFuture<?> future;
        private volatile AliyunStreamAsrClient aliyun;

        Session(WebSocketSession ws, String userId, String translateMode, LlmConfig llmConfig) {
            this.ws = ws;
            this.userId = userId;
            this.translateMode = translateMode;
            this.llmConfig = llmConfig;
        }

        void startAliyun() {
            AiProperties.Asr asr = aiProperties.getAsr();
            aliyun = new AliyunStreamAsrClient(
                    asr.getStreamEndpoint().trim(),
                    asr.getStreamApiKey().trim(),
                    asr.getStreamModel(),
                    asr.getLanguage(),
                    objectMapper,
                    new AliyunStreamAsrClient.Listener() {
                        @Override
                        public void onPartial(String text) {
                            if (!closed) {
                                send("partial", text, null);
                            }
                        }

                        @Override
                        public void onFinal(String text) {
                            if (closed) {
                                return;
                            }
                            String translation = translate(text, translateMode);
                            send("final", text, translation);
                        }

                        @Override
                        public void onError(String message) {
                            if (!closed) {
                                send("error", message, null);
                            }
                        }

                        @Override
                        public void onDone() {
                            if (!closed) {
                                send("done", "", null);
                            }
                        }
                    });
        }

        synchronized void append(byte[] pcm) {
            if (closed || pcm == null || pcm.length == 0) {
                return;
            }
            AliyunStreamAsrClient stream = aliyun;
            if (stream != null) {
                stream.sendAudio(pcm);
                return;
            }
            buffer.write(pcm, 0, pcm.length);
            if (rms(pcm) > VOICE_RMS_THRESHOLD) {
                hasVoice = true;
                lastVoiceAt = System.currentTimeMillis();
            }
        }

        void tick() {
            if (closed || finishing || !busy.compareAndSet(false, true)) {
                return;
            }
            try {
                int size = buffer.size();
                if (size < MIN_PARTIAL_BYTES) {
                    return;
                }
                long now = System.currentTimeMillis();
                boolean silent = hasVoice && now - lastVoiceAt >= SILENCE_MS;
                if (!hasVoice && size >= BYTES_PER_SECOND * 2) {
                    synchronized (this) {
                        buffer.reset();
                    }
                    return;
                }
                boolean force = silent || size >= MAX_UTTERANCE_BYTES;
                String text = recognizeSnapshot(size);
                if (text.isEmpty()) {
                    if (force) {
                        clearBuffer();
                    }
                    return;
                }
                if (force || endsSentence(text)) {
                    clearBuffer();
                    String translation = translate(text, translateMode);
                    send("final", text, translation);
                } else {
                    send("partial", text, null);
                }
            } catch (Exception e) {
                log.debug("实时转写处理失败: {}", e.getMessage());
                send("error", "实时转写暂不可用", null);
            } finally {
                busy.set(false);
            }
        }

        void finish() {
            if (closed) {
                return;
            }
            AliyunStreamAsrClient stream = aliyun;
            if (stream != null) {
                stream.finish();
                return;
            }
            if (finishing) {
                return;
            }
            finishing = true;
            try {
                int size = buffer.size();
                if (size >= MIN_PARTIAL_BYTES) {
                    String text = recognizeSnapshot(size);
                    if (!text.isEmpty()) {
                        String translation = translate(text, translateMode);
                        send("final", text, translation);
                    }
                }
            } catch (Exception e) {
                log.debug("实时转写收尾失败: {}", e.getMessage());
            } finally {
                clearBuffer();
                send("done", "", null);
            }
        }

        void shutdown() {
            closed = true;
            if (future != null) {
                future.cancel(true);
            }
            AliyunStreamAsrClient stream = aliyun;
            if (stream != null) {
                stream.close();
            }
            clearBuffer();
            sessions.remove(ws.getId());
        }

        private synchronized void clearBuffer() {
            buffer.reset();
            hasVoice = false;
            lastVoiceAt = 0L;
        }

        private String recognizeSnapshot(int size) throws Exception {
            byte[] pcm;
            synchronized (this) {
                pcm = buffer.toByteArray();
            }
            if (pcm.length == 0) {
                return "";
            }
            Path temp = Files.createTempFile("live-pcm-", ".wav");
            try {
                Files.write(temp, wrapWav(pcm));
                AsrResult result = asrClient.transcribe(
                        temp, aiProperties.getAsr().getLanguage(), pcm.length * 1000L / BYTES_PER_SECOND);
                String text = result == null || result.text() == null ? "" : result.text().strip();
                return text.replaceAll("<\\|[^|]*\\|>", "").strip();
            } finally {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                }
            }
        }

        private String translate(String text, String mode) {
            if (TRANSLATE_OFF.equals(mode) || text == null || text.isBlank()) {
                return null;
            }
            String systemPrompt;
            if (TRANSLATE_ZH_TO_EN.equals(mode)) {
                systemPrompt = "你是课堂录音翻译助手。请把用户给出的课堂转写片段翻译成自然、简洁的英文；"
                        + "如果原文已经是英文，请原样返回，不要添加解释、标题或额外内容。";
            } else {
                systemPrompt = "你是课堂录音翻译助手。请把用户给出的课堂转写片段翻译成简体中文；"
                        + "如果原文已经是中文，请原样返回，不要添加解释、标题或额外内容。";
            }
            try {
                LlmConfig config = llmConfig;
                if (config == null) {
                    config = userAiConfigService.resolve(userId);
                    llmConfig = config;
                }
                LlmResult result = llmClient.completeChat(config, systemPrompt, text);
                String translated = result == null || result.content() == null ? "" : result.content().strip();
                return translated.isEmpty() ? null : translated;
            } catch (Exception e) {
                return null;
            }
        }

        private void send(String type, String text, String translation) {
            if (closed || !ws.isOpen()) {
                return;
            }
            try {
                var node = objectMapper.createObjectNode();
                node.put("type", type);
                if (text != null) {
                    node.put("text", text);
                }
                if (translation != null) {
                    node.put("translation", translation);
                }
                synchronized (ws) {
                    if (ws.isOpen()) {
                        ws.sendMessage(new TextMessage(objectMapper.writeValueAsString(node)));
                    }
                }
            } catch (Exception e) {
                log.debug("发送实时转写结果失败: {}", e.getMessage());
            }
        }

        private boolean endsSentence(String text) {
            if (text.isEmpty()) {
                return false;
            }
            char last = text.charAt(text.length() - 1);
            return "。！？.!?".indexOf(last) >= 0;
        }

        private double rms(byte[] pcm) {
            int samples = pcm.length / 2;
            if (samples == 0) {
                return 0;
            }
            ByteBuffer bb = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
            double sum = 0;
            for (int i = 0; i < samples; i++) {
                double v = bb.getShort();
                sum += v * v;
            }
            return Math.sqrt(sum / samples);
        }

        private byte[] wrapWav(byte[] pcm) {
            int dataLen = pcm.length;
            ByteBuffer out = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN);
            out.put("RIFF".getBytes());
            out.putInt(36 + dataLen);
            out.put("WAVE".getBytes());
            out.put("fmt ".getBytes());
            out.putInt(16);
            out.putShort((short) 1);
            out.putShort((short) 1);
            out.putInt(SAMPLE_RATE);
            out.putInt(BYTES_PER_SECOND);
            out.putShort((short) 2);
            out.putShort((short) 16);
            out.put("data".getBytes());
            out.putInt(dataLen);
            out.put(pcm);
            return out.array();
        }
    }
}
