package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.common.ApiException;
import com.classnote.aiclassnoteasr.common.ErrorCode;
import com.classnote.aiclassnoteasr.config.AiProperties;
import com.classnote.aiclassnoteasr.dto.LiveTranscriptResponse;
import com.classnote.aiclassnoteasr.service.ai.AiCallException;
import com.classnote.aiclassnoteasr.service.ai.AsrClient;
import com.classnote.aiclassnoteasr.service.ai.AsrResult;
import com.classnote.aiclassnoteasr.service.ai.LlmClient;
import com.classnote.aiclassnoteasr.service.ai.LlmConfig;
import com.classnote.aiclassnoteasr.service.ai.LlmResult;
import com.classnote.aiclassnoteasr.service.ai.UserAiConfigService;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

@Service
public class LiveTranscriptionService {

    private final AsrClient asrClient;
    private final LlmClient llmClient;
    private final UserAiConfigService userAiConfigService;
    private final AiProperties aiProperties;

    public LiveTranscriptionService(AsrClient asrClient, LlmClient llmClient,
                                    UserAiConfigService userAiConfigService,
                                    AiProperties aiProperties) {
        this.asrClient = asrClient;
        this.llmClient = llmClient;
        this.userAiConfigService = userAiConfigService;
        this.aiProperties = aiProperties;
    }

    public LiveTranscriptResponse transcribe(String userId, MultipartFile file, boolean translate) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "音频片段不能为空");
        }

        Path temp = null;
        try {
            temp = Files.createTempFile("live-", ".m4a");
            try (var in = file.getInputStream()) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            AsrResult result = asrClient.transcribe(
                    temp,
                    aiProperties.getAsr().getLanguage(),
                    0L
            );
            String text = result == null || result.text() == null ? "" : result.text().strip();
            String translation = null;
            if (translate && !text.isEmpty()) {
                translation = translateToChinese(userId, text);
            }
            return new LiveTranscriptResponse(text, translation);
        } catch (IOException e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "读取实时音频片段失败：" + e.getMessage());
        } catch (AiCallException e) {
            if ("AI_NOT_CONFIGURED".equals(e.getCode())) {
                throw new ApiException(ErrorCode.AI_NOT_CONFIGURED, "服务端未配置 ASR 服务，请在后端填写密钥与端点");
            }
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "实时转写失败：" + e.getMessage());
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                }
            }
        }
    }

    private String translateToChinese(String userId, String text) {
        try {
            LlmConfig llmConfig = userAiConfigService.resolve(userId);
            LlmResult result = llmClient.completeChat(
                    llmConfig,
                    "你是课堂录音翻译助手。请把用户给出的课堂转写片段翻译成简体中文；"
                            + "如果原文已经是中文，请原样返回，不要添加解释、标题或额外内容。",
                    text
            );
            String translated = result == null || result.content() == null ? "" : result.content().strip();
            return translated.isEmpty() ? null : translated;
        } catch (AiCallException e) {
            return null;
        }
    }
}
