package com.hify.chat.service;

import com.hify.chat.domain.ChatMessage;
import com.hify.chat.domain.Conversation;
import com.hify.chat.enums.ChatErrorCode;
import com.hify.chat.mapper.ChatMessageMapper;
import com.hify.common.exception.BizException;
import com.hify.framework.sse.SseEmitterHelper;
import com.hify.framework.sse.SseEvent;
import com.hify.system.dto.response.AppDetailVO;
import com.hify.workflow.dto.response.WorkflowInstanceEventVO;
import com.hify.workflow.dto.response.WorkflowNodeEventVO;
import com.hify.workflow.service.WorkflowRunListener;
import com.hify.workflow.service.WorkflowRunService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 工作流型应用的流式编排：把一次工作流运行「翻译」成对话的 SSE 协议。
 *
 * <h3>帧序列</h3>
 * <pre>
 * meta          {conversationId, appType:'WORKFLOW', workflow:{definitionId,name,version}}
 * node_started  {instanceId, nodeId, nodeType, status}                     × N（节点进度）
 * node_finished {instanceId, nodeId, nodeType, status, errorMsg, endTime}  × N
 * token         {content}                      运行成功时一次性给出最终答案
 * usage         {promptTokens, completionTokens, totalTokens}  尽力而为
 * done / error  同既有对话协议
 * </pre>
 *
 * <p><b>不做 LLM 节点的 token 级流式</b>（决策）：工作流的回答来自结束节点合并的上游输出，
 * 中间任何一步都可能改写它，逐 token 透传会得到一个会被后续节点推翻的「半截答案」。
 * 代价是用户要等整张图跑完才看到字——用节点进度条补偿这个过程。</p>
 *
 * <h3>为什么要挂监听器而不是订阅 SSE 注册表</h3>
 * 见 {@link WorkflowRunListener}：事件从提交那一刻就可能广播，回调必须<b>先于提交</b>就位。
 * 这里在 {@code workflowRunService.run(...)} 之前就把 bridge 传进去。</p>
 *
 * <h3>线程模型</h3>
 * 本类的 {@link #stream} 跑在 Tomcat 线程上（同步调 {@code run}，它只做校验 + 落库 + 提交，立刻返回），
 * bridge 的回调跑在引擎线程上——所以回调里<b>只做转发与收尾</b>，不查库、不阻塞。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowChatStreamer {

    /** 输出为空时的提示（SUCCESS 但没产出可展示文本，通常是结束节点没接上产出 text 的节点） */
    private static final String EMPTY_OUTPUT_MESSAGE = ChatErrorCode.WORKFLOW_EMPTY_OUTPUT.getMessage();

    private final WorkflowRunService workflowRunService;
    private final WorkflowChatResolver workflowChatResolver;
    private final ChatMessageMapper chatMessageMapper;

    /**
     * 启动一次工作流运行并以 SSE 跟随它的进度。
     *
     * @param app        工作流型应用（调用方已过 {@code requireEnabledApp}）
     * @param conversation 会话（调用方已落库用户消息）
     * @param userMessage 本次的用户消息（其内容作为工作流入参）
     * @param workflow   已校验「已发布」的工作流（调用方已过 {@code requirePublished}）
     */
    public SseEmitter stream(AppDetailVO app, Conversation conversation, ChatMessage userMessage,
                             WorkflowChatResolver.PublishedWorkflow workflow) {
        SseEmitter emitter = SseEmitterHelper.createEmitter();

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("conversationId", String.valueOf(conversation.getId()));
        meta.put("appType", "WORKFLOW");
        Map<String, Object> wfMeta = new LinkedHashMap<>();
        wfMeta.put("definitionId", workflow.definitionId());
        wfMeta.put("name", workflow.name());
        wfMeta.put("version", workflow.version());
        meta.put("workflow", wfMeta);
        if (!SseEmitterHelper.send(emitter, SseEvent.meta(meta))) {
            // 首帧就发不出去：对端已断，连运行都不必启动（省一次工作流执行）
            SseEmitterHelper.complete(emitter);
            return emitter;
        }

        Bridge bridge = new Bridge(emitter, conversation, userMessage);
        try {
            Long instanceId = workflowRunService.run(workflow.definitionId(),
                    workflowChatResolver.buildInputs(userMessage.getContent()), bridge);
            // run() 返回前实例就可能已跑完（start→end 这种图毫秒级），所以 instanceId 以事件里带的为准；
            // 这里只是补上「一个事件都还没回调、用户就点了停止」时缺的那个 id
            bridge.bindInstance(instanceId);
        } catch (BizException e) {
            // 提交阶段的失败（并发上限 5011、画布不合法 5007/5008、实例落库失败等）：
            // 透传原始文案，裸 6010 会丢掉「已达上限 20，请稍后重试」这类有用信息
            log.warn("工作流提交失败: appId={}, definitionId={}, code={}, message={}",
                    app.getId(), workflow.definitionId(), e.getErrorCode(), e.getMessage());
            bridge.fail(ChatErrorCode.WORKFLOW_RUN_FAILED, e.getMessage());
        } catch (Exception e) {
            log.error("工作流提交异常: appId={}, definitionId={}", app.getId(), workflow.definitionId(), e);
            bridge.fail(ChatErrorCode.WORKFLOW_RUN_FAILED, ChatErrorCode.WORKFLOW_RUN_FAILED.getMessage());
        }
        return emitter;
    }

    /**
     * 运行事件 → SSE 帧的桥接器。
     *
     * <p>回调都在引擎线程上，必须快速返回（见 {@link WorkflowRunListener} 的线程义务）。</p>
     */
    private final class Bridge implements WorkflowRunListener {

        private final SseEmitter emitter;
        private final Conversation conversation;
        private final ChatMessage userMessage;

        /** 运行实例 id：以事件里带的为准（run() 返回前就可能已有事件） */
        private final AtomicReference<Long> instanceId = new AtomicReference<>();

        /** 客户端断连：一旦置位就不再发帧，且只取消一次 */
        private final AtomicBoolean disconnected = new AtomicBoolean();

        /** 终态收尾只能走一次（成功/失败/取消都往这里汇） */
        private final AtomicBoolean finished = new AtomicBoolean();

        /** 用户点了停止但此刻还不知道 instanceId：记下来，等 run() 返回后补取消 */
        private final AtomicBoolean cancelPending = new AtomicBoolean();

        private Bridge(SseEmitter emitter, Conversation conversation, ChatMessage userMessage) {
            this.emitter = emitter;
            this.conversation = conversation;
            this.userMessage = userMessage;
        }

        @Override
        public void onNodeStarted(WorkflowNodeEventVO event) {
            remember(event.instanceId());
            if (disconnected.get()) {
                return;
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("instanceId", event.instanceId());
            payload.put("nodeId", event.nodeId());
            payload.put("nodeType", event.nodeType());
            payload.put("status", event.status());
            send(SseEvent.of("node_started", payload));
        }

        @Override
        public void onNodeFinished(WorkflowNodeEventVO event) {
            remember(event.instanceId());
            if (disconnected.get()) {
                return;
            }
            // 不带 output：节点输出可能很大（一份检索结果就是几十 KB），要看明细去「运行详情」抽屉
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("instanceId", event.instanceId());
            payload.put("nodeId", event.nodeId());
            payload.put("nodeType", event.nodeType());
            payload.put("status", event.status());
            payload.put("errorMsg", event.errorMsg());
            payload.put("endTime", event.endTime());
            send(SseEvent.of("node_finished", payload));
        }

        @Override
        public void onInstanceFinished(WorkflowInstanceEventVO event) {
            remember(event.instanceId());
            if (!finished.compareAndSet(false, true)) {
                return;
            }
            try {
                if ("SUCCESS".equals(event.status())) {
                    handleSuccess(event);
                } else {
                    // FAILED / CANCELLED 都走这里。CANCELLED 时引擎本就把 output 置 null，
                    // 「取消后没有半截答案」是引擎的既定语义，不是这里的取舍。
                    String detail = event.errorMsg() != null ? event.errorMsg() : ChatErrorCode.WORKFLOW_RUN_FAILED.getMessage();
                    log.info("工作流运行未成功，对话侧以错误收尾: conversationId={}, instanceId={}, status={}",
                            conversation.getId(), event.instanceId(), event.status());
                    send(SseEvent.error(ChatErrorCode.WORKFLOW_RUN_FAILED.getCode(), detail));
                }
            } finally {
                SseEmitterHelper.complete(emitter);
            }
        }

        /** 运行成功：一次性给出答案 + 用量，并落 assistant 消息 */
        private void handleSuccess(WorkflowInstanceEventVO event) {
            String answer = workflowChatResolver.extractAnswer(event.output());
            if (answer.isBlank()) {
                log.warn("工作流运行成功但输出无文本: conversationId={}, instanceId={}",
                        conversation.getId(), event.instanceId());
                send(SseEvent.error(ChatErrorCode.WORKFLOW_EMPTY_OUTPUT.getCode(), EMPTY_OUTPUT_MESSAGE));
                return;
            }
            WorkflowChatResolver.WorkflowUsage usage = workflowChatResolver.extractUsage(event.output());
            // 客户端已断也要落库：结果已经产生、成本已经花掉，不落就等于白烧 token 且历史缺一条回答
            saveAssistantMessage(answer, usage, event.instanceId());
            if (disconnected.get()) {
                return;
            }
            send(SseEvent.token(answer));
            if (usage.totalTokens() > 0 || usage.promptTokens() > 0 || usage.completionTokens() > 0) {
                send(SseEvent.usage(usage));
            }
            send(SseEvent.done());
        }

        /** 提交阶段就失败（run 抛异常），连实例都没有 */
        void fail(ChatErrorCode errorCode, String detail) {
            if (!finished.compareAndSet(false, true)) {
                return;
            }
            send(SseEvent.error(errorCode.getCode(), detail));
            SseEmitterHelper.complete(emitter);
        }

        /** run() 返回后补绑实例 id，并兑现「还不知道 id 时收到的取消」 */
        void bindInstance(Long id) {
            remember(id);
            if (cancelPending.compareAndSet(true, false)) {
                cancelRun();
            }
        }

        private void remember(Long id) {
            if (id != null) {
                instanceId.compareAndSet(null, id);
            }
        }

        private void send(SseEvent event) {
            if (!SseEmitterHelper.send(emitter, event)) {
                disconnect();
            }
        }

        /**
         * 客户端断连：对话里的「停止」应该真的把工作流停下来。
         *
         * <p>不这么做的话，用户关掉页面后引擎仍会把整张图（含若干次 LLM 调用）跑完——
         * 白烧 token 还占着并发额度。{@code cancel} 是幂等的，实例已终态时它直接返回。</p>
         */
        private void disconnect() {
            if (!disconnected.compareAndSet(false, true)) {
                return;
            }
            log.info("对话客户端断连，取消工作流运行: conversationId={}, instanceId={}",
                    conversation.getId(), instanceId.get());
            cancelRun();
        }

        private void cancelRun() {
            Long id = instanceId.get();
            if (id == null) {
                // run() 还没返回，实例 id 未知：挂起，等 bindInstance 兑现
                cancelPending.set(true);
                return;
            }
            try {
                workflowRunService.cancel(id);
            } catch (Exception e) {
                // 取消失败不能反过来影响对话线程（对端已经走了），记日志即可
                log.warn("断连后取消工作流失败: instanceId={}", id, e);
            }
        }

        /** 落 assistant 消息（带 wfInstanceId，供前端打开「运行详情」） */
        private void saveAssistantMessage(String content, WorkflowChatResolver.WorkflowUsage usage, Long wfInstanceId) {
            try {
                ChatMessage message = new ChatMessage();
                message.setConversationId(conversation.getId());
                message.setRole("assistant");
                message.setContent(content);
                message.setPromptTokens(usage.promptTokens());
                message.setCompletionTokens(usage.completionTokens());
                message.setWfInstanceId(wfInstanceId);
                message.setCreateTime(LocalDateTime.now());
                chatMessageMapper.insert(message);
            } catch (Exception e) {
                // 落库失败不回 error 帧：答案已经完整发给用户了，报错反而让人以为没跑成
                log.error("工作流回答落库失败: conversationId={}, instanceId={}",
                        conversation.getId(), wfInstanceId, e);
            }
        }
    }
}
