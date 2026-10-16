package com.hify.chat.controller;

import com.hify.chat.dto.request.ChatStreamRequest;
import com.hify.chat.dto.request.ConversationQuery;
import com.hify.chat.dto.response.ChatMessageVO;
import com.hify.chat.dto.response.ConversationVO;
import com.hify.chat.service.ChatService;
import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 对话接口：/api/v1/chat（登录态可访问，鉴权由 sa-token 拦截器统一保证）。
 *
 * <p>stream 为 SSE 接口：直接返回 {@link SseEmitter}，不走 Result 包装
 * （协议见 tech-solutions 1.4：meta / token / usage / done / error）。</p>
 */
@RestController
@RequestMapping("/api/v1/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    /** 会话分页（当前用户 + 应用维度） */
    @GetMapping("/conversations")
    public Result<PageResult<ConversationVO>> pageConversations(@Valid ConversationQuery query) {
        return Result.ok(chatService.pageConversations(query));
    }

    /** 新建空会话 */
    @PostMapping("/conversations")
    public Result<ConversationVO> createConversation(@RequestParam Long appId) {
        return Result.ok(chatService.createConversation(appId));
    }

    /** 删除会话（逻辑删） */
    @DeleteMapping("/conversations/{id}")
    public Result<Void> deleteConversation(@PathVariable Long id) {
        chatService.deleteConversation(id);
        return Result.ok();
    }

    /** 消息分页（时间正序） */
    @GetMapping("/conversations/{id}/messages")
    public Result<PageResult<ChatMessageVO>> pageMessages(@PathVariable Long id,
                                                          @RequestParam(required = false) Integer page,
                                                          @RequestParam(required = false) Integer pageSize) {
        return Result.ok(chatService.pageMessages(id, page, pageSize));
    }

    /** 流式对话（SSE） */
    @PostMapping("/stream")
    public SseEmitter stream(@Valid @RequestBody ChatStreamRequest request) {
        return chatService.streamChat(request);
    }
}
