package com.classnote.aiclassnoteasr.service.ai;

import com.classnote.aiclassnoteasr.dto.ChatTurn;

import java.util.List;

public interface LlmClient {

    LlmResult complete(LlmConfig config, String systemPrompt, String userPrompt);

    /** 普通对话：不强制 JSON 输出，返回模型自然语言回答。 */
    LlmResult completeChat(LlmConfig config, String systemPrompt, String userPrompt);

    /** 带多轮历史的普通对话：messages 按 system → history → user 组装。 */
    LlmResult completeChat(LlmConfig config, String systemPrompt, List<ChatTurn> history,
                           String userPrompt);
}
