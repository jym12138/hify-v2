package com.hify.chat.service;

import com.hify.chat.domain.ChatMessage;
import com.hify.chat.domain.Conversation;

/**
 * 「一轮对话的前置写入」独立成 bean：解析/新建会话 + 落用户消息 + 补写标题。
 *
 * <p><b>为什么必须独立成 bean 而不是留在 {@code ChatServiceImpl} 的私有方法里</b>：
 * 工作流型应用要在用户消息落库<b>之后</b>启动一次运行，而 {@code WorkflowRunService#run}
 * 自己没有事务——如果这些写入和启动运行同处一个事务，引擎线程在另一个连接上根本看不到
 * 未提交的 {@code wf_instance} 行，收尾时的 CAS（{@code WHERE status='RUNNING'}）会失败，
 * 终态事件与监听器回调都不会发生，对话侧的 emitter（无超时）就永远挂着。</p>
 *
 * <p>所以 {@code streamChat} 去掉了 {@code @Transactional}，改为调用本接口的
 * {@link #prepare} —— 它自带事务，方法返回时写入已提交，随后再启动运行。
 * 这也符合 docs/db-standards.md §6.4.1「禁止在事务内做远程调用/SSE 等待」。</p>
 */
public interface ChatTurnService {

    /**
     * 一轮对话的写库前置：校验会话归属（或新建会话）→ 落用户消息 → 首条消息补写标题。
     *
     * <p>整体在一个事务里：用户消息与新建的会话必须一起可见，否则会出现「有消息没会话」
     * 或「空会话占了列表」。返回即已提交，调用方可以放心去启动工作流运行。</p>
     *
     * @param appId          应用 id（新建会话时写入）
     * @param userId         当前登录用户 id
     * @param conversationId 会话 id；null = 首条消息，自动新建
     * @param message        用户输入
     */
    Turn prepare(Long appId, Long userId, Long conversationId, String message);

    /**
     * 查当前用户会话，不存在或不归属抛 6001（{@code pageMessages} / {@code deleteConversation} 复用）。
     */
    Conversation requireOwnConversation(Long conversationId, Long userId);

    /**
     * 一轮对话的前置结果。
     *
     * @param conversation 会话（新建的或已存在的）
     * @param userMessage  刚落库的用户消息（含雪花主键）
     */
    record Turn(Conversation conversation, ChatMessage userMessage) {
    }
}
