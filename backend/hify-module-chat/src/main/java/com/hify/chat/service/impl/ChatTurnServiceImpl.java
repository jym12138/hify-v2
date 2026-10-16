package com.hify.chat.service.impl;

import com.hify.chat.domain.ChatMessage;
import com.hify.chat.domain.Conversation;
import com.hify.chat.enums.ChatErrorCode;
import com.hify.chat.exception.ChatException;
import com.hify.chat.mapper.ChatMessageMapper;
import com.hify.chat.mapper.ConversationMapper;
import com.hify.chat.service.ChatTurnService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 一轮对话的前置写入实现（见 {@link ChatTurnService} 的「为什么独立成 bean」）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatTurnServiceImpl implements ChatTurnService {

    /** 会话标题长度（首条用户消息截断） */
    private static final int TITLE_MAX_LENGTH = 30;

    /** 新建会话的初始标题（首条消息落库后补写为消息摘要） */
    private static final String DEFAULT_TITLE = "新会话";

    private final ConversationMapper conversationMapper;
    private final ChatMessageMapper chatMessageMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Turn prepare(Long appId, Long userId, Long conversationId, String message) {
        Conversation conversation;
        if (conversationId != null) {
            conversation = requireOwnConversation(conversationId, userId);
            if (!conversation.getAppId().equals(appId)) {
                throw new ChatException(ChatErrorCode.CONVERSATION_NOT_FOUND, "会话与应用不匹配");
            }
        } else {
            conversation = new Conversation();
            conversation.setAppId(appId);
            conversation.setUserId(userId);
            conversation.setTitle(buildTitle(message));
            conversationMapper.insert(conversation);
        }

        ChatMessage userMessage = saveMessage(conversation.getId(), "user", message, 0L, 0L);
        if (DEFAULT_TITLE.equals(conversation.getTitle())) {
            conversation.setTitle(buildTitle(message));
            conversationMapper.updateById(conversation);
        }
        return new Turn(conversation, userMessage);
    }

    @Override
    public Conversation requireOwnConversation(Long conversationId, Long userId) {
        Conversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || conversation.getUserId() == null
                || !conversation.getUserId().equals(userId)) {
            throw new ChatException(ChatErrorCode.CONVERSATION_NOT_FOUND);
        }
        return conversation;
    }

    /** 消息落库（只增）；返回落库后的消息（含雪花主键，供拼 prompt 时排除当前消息） */
    private ChatMessage saveMessage(Long conversationId, String role, String content,
                                    Long promptTokens, Long completionTokens) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        message.setPromptTokens(promptTokens);
        message.setCompletionTokens(completionTokens);
        message.setCreateTime(LocalDateTime.now());
        chatMessageMapper.insert(message);
        return message;
    }

    /** 首条消息生成会话标题：去空白换行后截断 */
    private String buildTitle(String message) {
        String compact = message.replaceAll("\\s+", " ").trim();
        return compact.length() <= TITLE_MAX_LENGTH ? compact : compact.substring(0, TITLE_MAX_LENGTH) + "…";
    }
}
