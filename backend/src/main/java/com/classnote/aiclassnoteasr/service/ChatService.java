package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.common.ApiException;
import com.classnote.aiclassnoteasr.common.ErrorCode;
import com.classnote.aiclassnoteasr.dto.ChatReference;
import com.classnote.aiclassnoteasr.dto.ChatRequest;
import com.classnote.aiclassnoteasr.dto.ChatResponse;
import com.classnote.aiclassnoteasr.dto.ChatTurn;
import com.classnote.aiclassnoteasr.service.ai.AiCallException;
import com.classnote.aiclassnoteasr.service.ai.LlmClient;
import com.classnote.aiclassnoteasr.service.ai.LlmConfig;
import com.classnote.aiclassnoteasr.service.ai.LlmResult;
import com.classnote.aiclassnoteasr.service.ai.UserAiConfigService;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ChatService {

    private static final int MAX_REFERENCE_CHARS = 12000;
    private static final int MAX_HISTORY_TURNS = 12;

    private final LlmClient llmClient;
    private final UserAiConfigService userAiConfigService;

    public ChatService(LlmClient llmClient, UserAiConfigService userAiConfigService) {
        this.llmClient = llmClient;
        this.userAiConfigService = userAiConfigService;
    }

    public ChatResponse chat(String userId, ChatRequest request) {
        String question = request == null || request.question() == null ? "" : request.question().strip();
        if (question.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "问题不能为空");
        }
        StringBuilder system = new StringBuilder();
        system.append("你是「聆简」App 里的 AI 助手「小聆」。你的定位是用户的笔记库助手，同时也是普通聊天助手。\n")
                .append("你能做的事：\n")
                .append("1) 沉淀与整理：用户的会议录音、文档等在 App 里转写/导入成笔记，沉淀在笔记库中；你可以帮他记录、查找、整理和解读这些笔记。\n")
                .append("2) 笔记问答：问题与笔记相关时，依据参考笔记内容回答，并引用出处；不要编造笔记里没有的内容。\n")
                .append("3) 普通聊天：没有笔记加持时，你也可以像普通聊天助手一样闲聊、解答通用问题、给建议和思路。\n")
                .append("回答要求：\n")
                .append("1) 用中文，语气自然亲切、简洁，通常 100~300 字；\n")
                .append("2) 输出尽量分点、短句，避免一大段文字：可用 1. 2. 列点、**加粗**重点、小标题或表格；不要用代码块；\n")
                .append("3) 用户主动选择的参考笔记请优先依据它们回答；不要在回答末尾附加参考笔记或来源列表；\n")
                .append("4) 如果参考笔记为空，可以像普通聊天助手一样用通用知识回答，或请用户换个问法；不要编造笔记数量与内容；\n")
                .append("5) 用户让你整理总结或列出要点时，尽量按条给出可直接使用的内容；\n")
                .append("6) 用户发来网址时，说明自己无法打开外部网页，请对方把正文粘贴过来；\n")
                .append("7) 不知道就说不知道，不要编造事实。\n");

        List<ChatReference> references = request.references();
        if (references != null && !references.isEmpty()) {
            system.append("\n以下是与问题相关的参考笔记（标注「用户指定参考」的请优先依据它们回答）：\n");
            int used = 0;
            for (ChatReference ref : references) {
                if (ref == null || ref.content() == null || ref.content().isBlank()) {
                    continue;
                }
                if (used >= 6) {
                    break;
                }
                used++;
                String title = ref.title() == null ? "未命名笔记" : ref.title();
                String content = ref.content().strip();
                if (content.length() > MAX_REFERENCE_CHARS) {
                    content = content.substring(0, MAX_REFERENCE_CHARS) + "…";
                }
                system.append("【").append(title).append("】\n").append(content).append("\n\n");
            }
        } else {
            system.append("\n本次没有提供参考笔记，请直接像普通聊天助手一样回答；不要编造笔记内容。\n");
        }

        List<ChatTurn> history = request.history();
        if (history != null && history.size() > MAX_HISTORY_TURNS) {
            history = history.subList(history.size() - MAX_HISTORY_TURNS, history.size());
        }

        try {
            LlmConfig config = userAiConfigService.resolve(userId);
            LlmResult result = llmClient.completeChat(config, system.toString(), history, question);
            return new ChatResponse(result.content().strip());
        } catch (AiCallException e) {
            if ("AI_NOT_CONFIGURED".equals(e.getCode())) {
                throw new ApiException(ErrorCode.AI_NOT_CONFIGURED,
                        "未配置 AI 服务，请在「我的 → 设置 → AI 模型设置」中配置或联系管理员");
            }
            if ("AI_CONFIG_INVALID".equals(e.getCode())) {
                throw new ApiException(ErrorCode.AI_NOT_CONFIGURED, e.getMessage());
            }
            if ("LLM_AUTH_FAILED".equals(e.getCode()) || "LLM_BAD_REQUEST".equals(e.getCode())) {
                throw new ApiException(ErrorCode.INTERNAL_ERROR,
                        "AI 回答失败：" + e.getMessage() + "，请到「我的 → 设置 → AI 模型设置」检查配置");
            }
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "AI 回答失败：" + e.getMessage());
        }
    }
}
