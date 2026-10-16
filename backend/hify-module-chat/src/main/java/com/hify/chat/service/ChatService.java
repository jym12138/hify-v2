package com.hify.chat.service;

import com.hify.chat.dto.request.ChatStreamRequest;
import com.hify.chat.dto.request.ConversationQuery;
import com.hify.common.result.PageResult;
import com.hify.chat.dto.response.ChatMessageVO;
import com.hify.chat.dto.response.ConversationVO;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 对话业务：会话管理 + 流式编排（RAG 检索 → 拼 prompt → 流式透传 → 落库消息、引用快照与调用日志）。
 */
public interface ChatService {

    /** 会话分页（当前用户 + 应用维度，按最近活跃倒序） */
    PageResult<ConversationVO> pageConversations(ConversationQuery query);

    /** 新建空会话（标题稍后由首条消息更新） */
    ConversationVO createConversation(Long appId);

    /** 删除会话（逻辑删；消息保留不占会话列表） */
    void deleteConversation(Long id);

    /** 消息分页（按时间正序，默认拉最近 100 条） */
    PageResult<ChatMessageVO> pageMessages(Long conversationId, Integer page, Integer pageSize);

    /**
     * 流式对话（SSE）：校验应用/会话 → 落用户消息 → 返回 emitter 与 meta →
     * 线程池内【RAG 检索（应用绑定的知识库）→ 拼 prompt → 发 reference → 流式透传】→
     * onComplete 落 assistant 消息 + 引用快照 + llm_call_log 价格快照。
     *
     * @return SseEmitter（0 = 不超时；协议见 tech-solutions 1.4，不走 Result 包装）
     */
    SseEmitter streamChat(ChatStreamRequest request);
}
