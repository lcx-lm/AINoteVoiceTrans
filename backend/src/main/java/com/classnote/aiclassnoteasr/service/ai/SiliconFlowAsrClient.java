package com.classnote.aiclassnoteasr.service.ai;

import com.classnote.aiclassnoteasr.config.AiProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class SiliconFlowAsrClient implements AsrClient {

    private static final Logger log = LoggerFactory.getLogger(SiliconFlowAsrClient.class);
    private static final Pattern ASR_TAG = Pattern.compile("<\\|[^|]*\\|>");

    private final AiProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public SiliconFlowAsrClient(AiProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Override
    public AsrResult transcribe(Path audioPath, String language, long durationMs) {
        AiProperties.Asr asr = properties.getAsr();
        if (isBlank(asr.getEndpoint()) || isBlank(asr.getApiKey())
                || asr.getApiKey().toUpperCase().startsWith("CHANGE_ME")) {
            throw new AiCallException("AI_NOT_CONFIGURED", "服务端未配置 ASR 密钥或端点", false);
        }

        byte[] audioBytes;
        try {
            audioBytes = Files.readAllBytes(audioPath);
        } catch (IOException e) {
            throw new AiCallException("AUDIO_FILE_MISSING", "音频文件不可读", false);
        }

        String extension = extensionOf(audioPath);
        String filename = "part." + extension;
        String contentType = contentTypeOf(extension);
        String boundary = "----ClassNoteBoundary" + UUID.randomUUID().toString().replace("-", "");
        byte[] multipartBody = buildMultipartBody(
                boundary, asr, language, audioBytes, filename, contentType);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(asr.getEndpoint()))
                .timeout(Duration.ofSeconds(Math.max(10, asr.getTimeoutSeconds())))
                .header("Authorization", "Bearer " + asr.getApiKey())
                .header("Accept", "application/json")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody))
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new AiCallException("ASR_TIMEOUT", "ASR 请求超时", true);
        } catch (IOException e) {
            throw new AiCallException("ASR_UPSTREAM_ERROR", "ASR 网络连接失败", true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiCallException("ASR_UPSTREAM_ERROR", "ASR 请求被中断", true);
        }

        int status = response.statusCode();
        String responseBody = response.body();
        if (status == 401 || status == 403) {
            log.warn("ASR 上游鉴权失败 HTTP {}", status);
            throw new AiCallException("ASR_AUTH_FAILED",
                    "ASR 服务鉴权失败（HTTP " + status + "）", false);
        }
        if (!(status >= 200 && status < 300)) {
            String loggedBody = responseBody == null ? "" : responseBody;
            if (loggedBody.length() > 500) {
                loggedBody = loggedBody.substring(0, 500);
            }
            log.warn("ASR 上游返回错误 HTTP {} body={}", status, loggedBody);
            if (status == 429 || status >= 500) {
                throw new AiCallException("ASR_UPSTREAM_ERROR",
                        "ASR 上游服务暂时不可用（HTTP " + status + "）", true);
            }
            throw new AiCallException("ASR_BAD_REQUEST",
                    "ASR 请求被上游拒绝（HTTP " + status + "）", false);
        }

        return parseResponse(responseBody, durationMs);
    }

    private byte[] buildMultipartBody(
            String boundary,
            AiProperties.Asr asr,
            String language,
            byte[] audioBytes,
            String filename,
            String contentType
    ) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeField(out, boundary, "model", asr.getModel());
        if (!asr.isPlainMode()) {
            writeField(out, boundary, "language", isBlank(language) ? asr.getLanguage() : language);
            writeField(out, boundary, "response_format", "verbose_json");
        }
        writeFile(out, boundary, "file", filename, contentType, audioBytes);
        writeAscii(out, "--" + boundary + "--\r\n");
        return out.toByteArray();
    }

    private void writeField(ByteArrayOutputStream out, String boundary, String name, String value) {
        String partHeader = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n";
        out.writeBytes(partHeader.getBytes(StandardCharsets.UTF_8));
        out.writeBytes((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
        out.writeBytes("\r\n".getBytes(StandardCharsets.ISO_8859_1));
    }

    private void writeFile(
            ByteArrayOutputStream out,
            String boundary,
            String name,
            String filename,
            String contentType,
            byte[] content
    ) {
        String partHeader = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name
                + "\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n";
        out.writeBytes(partHeader.getBytes(StandardCharsets.UTF_8));
        out.writeBytes(content);
        out.writeBytes("\r\n".getBytes(StandardCharsets.ISO_8859_1));
    }

    private void writeAscii(ByteArrayOutputStream out, String value) {
        out.writeBytes(value.getBytes(StandardCharsets.ISO_8859_1));
    }

    private AsrResult parseResponse(String body, long durationMs) {
        if (isBlank(body)) {
            throw new AiCallException("ASR_EMPTY_RESULT", "ASR 未返回有效内容", false);
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (Exception e) {
            throw new AiCallException("ASR_UPSTREAM_ERROR", "ASR 响应不是合法 JSON", true);
        }

        String text = cleanText(root.path("text").asText(""));
        List<AsrSegment> segments = new ArrayList<>();
        JsonNode segmentNode = root.get("segments");
        if (segmentNode != null && segmentNode.isArray()) {
            for (JsonNode item : segmentNode) {
                String itemText = cleanText(item.path("text").asText(""));
                if (itemText.isEmpty()) {
                    continue;
                }
                long start = readTimeMs(item, "start_ms", "start");
                long end = readTimeMs(item, "end_ms", "end");
                if (end <= start) {
                    end = start + 1;
                }
                segments.add(new AsrSegment(start, end, itemText));
            }
        }

        // 单个分片可能只是静音或环境音，不能因为某一段为空就让整个任务失败。
        // 返回空结果由上层跳过该分片；所有分片都为空时才对任务报错。
        if (text.isEmpty() && segments.isEmpty()) {
            log.debug("ASR 分片未识别到文本，按空分片处理 durationMs={}", durationMs);
            return new AsrResult("", List.of());
        }
        if (text.isEmpty()) {
            StringBuilder joined = new StringBuilder();
            for (AsrSegment segment : segments) {
                if (!joined.isEmpty()) {
                    joined.append(' ');
                }
                joined.append(segment.text());
            }
            text = joined.toString();
        }
        if (segments.isEmpty()) {
            segments.add(new AsrSegment(0, Math.max(1, durationMs), text));
        }
        return new AsrResult(text, segments);
    }

    private long readTimeMs(JsonNode item, String msKey, String secondKey) {
        if (item.hasNonNull(msKey)) {
            return Math.max(0, Math.round(item.get(msKey).asDouble()));
        }
        if (item.hasNonNull(secondKey)) {
            return Math.max(0, Math.round(item.get(secondKey).asDouble() * 1000.0));
        }
        return 0;
    }

    private String cleanText(String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = ASR_TAG.matcher(raw).replaceAll("");
        return cleaned.replaceAll("\\s+", " ").strip();
    }

    private String extensionOf(Path audioPath) {
        String name = audioPath.getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "wav";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private String contentTypeOf(String extension) {
        return switch (extension) {
            case "mp3" -> "audio/mpeg";
            case "m4a", "mp4" -> "audio/mp4";
            case "aac" -> "audio/aac";
            case "ogg", "oga" -> "audio/ogg";
            case "webm" -> "audio/webm";
            case "amr" -> "audio/amr";
            default -> "audio/wav";
        };
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
