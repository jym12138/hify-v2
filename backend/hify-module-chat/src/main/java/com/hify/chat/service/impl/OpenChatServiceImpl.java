package com.hify.chat.service.impl;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.hify.chat.dto.request.OpenChatCompletionRequest;
import com.hify.chat.dto.request.OpenChatMessage;
import com.hify.chat.dto.response.OpenChatChoiceVO;
import com.hify.chat.dto.response.OpenChatCompletionVO;
import com.hify.chat.dto.response.OpenChatUsageVO;
import com.hify.chat.enums.ChatErrorCode;
import com.hify.chat.exception.ChatException;
import com.hify.chat.service.ChatAppResolver;
import com.hify.chat.service.ChatRagResolver;
import com.hify.chat.service.OpenChatService;
import com.hify.common.util.TokenEstimator;
import com.hify.framework.security.apikey.OpenApiContext;
import com.hify.framework.security.apikey.OpenApiPrincipal;
import com.hify.framework.sse.SseEmitterHelper;
import com.hify.llm.dto.request.LlmCallLogRequest;
import com.hify.llm.dto.request.LlmChatRequest;
import com.hify.llm.dto.request.LlmMessage;
import com.hify.llm.dto.response.LlmChatResponse;
import com.hify.llm.dto.response.LlmUsage;
import com.hify.llm.service.LlmCallLogService;
import com.hify.llm.service.LlmChatEndpoint;
import com.hify.llm.service.LlmClient;
import com.hify.llm.service.ModelService;
import com.hify.llm.service.StreamCallback;
import com.hify.system.dto.response.AppDetailVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;

/**
 * 开放对话接口实现（OpenAI 兼容，POST /v1/open/chat/completions）。
 *
 * <p>与 {@link ChatServiceImpl} 复用同一套「应用解析（{@link ChatAppResolver}）→ RAG 检索
 * （{@link ChatRagResolver}）→ 拼 prompt → 上游流式/非流式 → 价格快照记账」骨架，
 * 差异集中在三点：</p>
 * <ol>
 *   <li><b>无会话</b>：历史来自调用方 messages，不查库也不落库（故本类无 {@code @Transactional}，
 *       请求路径上没有任何写库动作，llm_call_log 由 llm 模块异步落）；</li>
 *   <li><b>应用来自 API Key</b>：{@code OpenApiContext} 里的 principal.appId，未绑定直接报 6005；</li>
 *   <li><b>协议是 OpenAI 分片</b>：{@code data: {...}} + {@code data: [DONE]}，而不是内部
 *       meta/reference/token/usage/done 事件（引用改挂首个分片的 {@code references} 扩展字段）。</li>
 * </ol>
 */
@Slf4j
@Service
public class OpenChatServiceImpl implements OpenChatService {

    /** 未配置提示词时的默认系统提示词（与内部对话一致，行为不该因入口而变） */
    private static final String DEFAULT_SYSTEM_PROMPT = "你是一个乐于助人的 AI 助手，请用简洁准确的语言回答问题。";

    private static final String OBJECT_COMPLETION = "chat.completion";
    private static final String OBJECT_CHUNK = "chat.completion.chunk";
    private static final String ROLE_ASSISTANT = "assistant";
    private static final String ROLE_USER = "user";
    private static final String FINISH_STOP = "stop";
    /** SSE 流结束标记（OpenAI 协议，非 JSON） */
    private static final String DONE_PAYLOAD = "[DONE]";

    private final ChatAppResolver chatAppResolver;
    private final ChatRagResolver chatRagResolver;
    private final ModelService modelService;
    private final LlmClient llmClient;
    private final LlmCallLogService llmCallLogService;
    private final ThreadPoolTaskExecutor llmExecutor;

    /** 整段 prompt（system + 调用方 messages）的 token 预算，超出即从最旧消息开始裁掉 */
    private final int promptTokenBudget;

    public OpenChatServiceImpl(ChatAppResolver chatAppResolver, ChatRagResolver chatRagResolver,
                               ModelService modelService, LlmClient llmClient,
                               LlmCallLogService llmCallLogService,
                               @Qualifier("llmExecutor") ThreadPoolTaskExecutor llmExecutor,
                               @Value("${hify.chat.prompt-token-budget:4000}") int promptTokenBudget) {
        this.chatAppResolver = chatAppResolver;
        this.chatRagResolver = chatRagResolver;
        this.modelService = modelService;
        this.llmClient = llmClient;
        this.llmCallLogService = llmCallLogService;
        this.llmExecutor = llmExecutor;
        this.promptTokenBudget = promptTokenBudget;
    }

    // ---------- 流式 ----------

    @Override
    public SseEmitter stream(OpenChatCompletionRequest request) {
        Long appId = requireAppId();
        AppDetailVO app = chatAppResolver.requireEnabledApp(appId);
        requireChatApp(app);
        chatAppResolver.requireChatModel(app);
        LlmChatEndpoint endpoint = modelService.resolveChatEndpoint(Long.valueOf(app.getModelId()));

        String completionId = newCompletionId();
        int created = nowSeconds();

        SseEmitter emitter = SseEmitterHelper.createEmitter();
        try {
            llmExecutor.submit(() -> doStream(app, endpoint, request, completionId, created, emitter));
        } catch (RejectedExecutionException e) {
            log.warn("开放接口流式线程池已满: appId={}", appId);
            sendError(emitter, ChatErrorCode.STREAM_BUSY, null);
        }
        return emitter;
    }

    /** 流式执行（llmExecutor 线程）：检索 → 首帧（角色 + 引用）→ 逐 token → 收尾帧 + [DONE] */
    private void doStream(AppDetailVO app, LlmChatEndpoint endpoint, OpenChatCompletionRequest request,
                          String completionId, int created, SseEmitter emitter) {
        long startMs = System.currentTimeMillis();
        StringBuilder answer = new StringBuilder();

        // ① 检索 + ② 拼 prompt：失败时尚未产生任何 token，直接以 error 帧收尾
        final ChatRagResolver.RagOutcome rag;
        final LlmChatRequest llmRequest;
        try {
            rag = chatRagResolver.resolve(app.getKbIds(), resolveQuery(request.getMessages()));
            llmRequest = buildLlmRequest(endpoint, app, request, rag.context().systemSuffix());
        } catch (Exception e) {
            log.error("开放接口检索或拼 prompt 失败: appId={}", app.getId(), e);
            sendError(emitter, ChatErrorCode.STREAM_ERROR, null);
            recordCallLog(app, endpoint, "FAILED", e.getMessage(), null, startMs);
            return;
        }

        // 首帧：OpenAI 约定带 role；引用与降级标记挂这一帧（扩展字段，客户端可忽略）
        if (!sendChunk(emitter, firstChunk(completionId, created, endpoint.modelName(), rag))) {
            log.info("开放接口客户端断连（首帧发送失败）: appId={}", app.getId());
            recordCallLog(app, endpoint, "FAILED", "client_disconnected", null, startMs);
            SseEmitterHelper.complete(emitter);
            return;
        }

        try {
            llmClient.streamChat(llmRequest, new StreamCallback() {
                @Override
                public void onToken(String deltaToken) {
                    answer.append(deltaToken);
                    // 断连即抛异常中断上游读取（适配器捕获 → onError，try-with-resources 关流）
                    if (!sendChunk(emitter, contentChunk(completionId, created, endpoint.modelName(), deltaToken))) {
                        throw new ClientDisconnectedException();
                    }
                }

                @Override
                public void onComplete(LlmUsage usage) {
                    LlmUsage u = usage == null ? new LlmUsage() : usage;
                    sendChunk(emitter, finishChunk(completionId, created, endpoint.modelName(), u));
                    SseEmitterHelper.sendData(emitter, DONE_PAYLOAD);
                    SseEmitterHelper.complete(emitter);
                    recordCallLog(app, endpoint, "SUCCESS", null, u, startMs);
                }

                @Override
                public void onError(Throwable t) {
                    if (t instanceof ClientDisconnectedException) {
                        log.info("开放接口客户端断连，停止上游读取: appId={}", app.getId());
                        recordCallLog(app, endpoint, "FAILED", "client_disconnected", null, startMs);
                        SseEmitterHelper.complete(emitter);
                        return;
                    }
                    log.error("开放接口模型流式输出出错: appId={}", app.getId(), t);
                    sendError(emitter, ChatErrorCode.STREAM_ERROR, t.getMessage());
                    recordCallLog(app, endpoint, "FAILED", t.getMessage(), null, startMs);
                }
            });
        } catch (Exception e) {
            // 提交后同步异常兜底（理论上适配器已全量回调 onError）
            log.error("开放接口流式调用未捕获异常: appId={}", app.getId(), e);
            sendError(emitter, ChatErrorCode.STREAM_ERROR, null);
            recordCallLog(app, endpoint, "FAILED", e.getMessage(), null, startMs);
        }
    }

    // ---------- 非流式 ----------

    @Override
    public OpenChatCompletionVO complete(OpenChatCompletionRequest request) {
        Long appId = requireAppId();
        AppDetailVO app = chatAppResolver.requireEnabledApp(appId);
        requireChatApp(app);
        chatAppResolver.requireChatModel(app);
        LlmChatEndpoint endpoint = modelService.resolveChatEndpoint(Long.valueOf(app.getModelId()));

        String completionId = newCompletionId();
        int created = nowSeconds();
        long startMs = System.currentTimeMillis();

        ChatRagResolver.RagOutcome rag = chatRagResolver.resolve(app.getKbIds(), resolveQuery(request.getMessages()));
        LlmChatRequest llmRequest = buildLlmRequest(endpoint, app, request, rag.context().systemSuffix());
        try {
            LlmChatResponse response = llmClient.chat(llmRequest);
            LlmUsage usage = response.getUsage() == null ? new LlmUsage() : response.getUsage();
            recordCallLog(app, endpoint, "SUCCESS", null, usage, startMs);
            return toCompletionVO(completionId, created, endpoint, response, usage, rag);
        } catch (Exception e) {
            log.error("开放接口非流式调用失败: appId={}", appId, e);
            recordCallLog(app, endpoint, "FAILED", e.getMessage(), null, startMs);
            String message = e.getMessage() != null ? e.getMessage() : ChatErrorCode.OPEN_API_CHAT_ERROR.getMessage();
            throw new ChatException(ChatErrorCode.OPEN_API_CHAT_ERROR, message);
        }
    }

    // ---------- 请求侧拼装 ----------

    /** 当前调用方归属的应用 id（API Key 未绑定应用直接报 6005） */
    private Long requireAppId() {
        OpenApiPrincipal principal = OpenApiContext.require();
        if (principal.getAppId() == null) {
            throw new ChatException(ChatErrorCode.OPEN_API_KEY_NO_APP);
        }
        return principal.getAppId();
    }

    /**
     * 开放接口只支持对话型应用。
     *
     * <p>工作流型应用在这里明确报错而不是「跑一下工作流」：OpenAI 兼容协议假定的是逐 token 的
     * chat completion，而工作流的回答要等整张图跑完才产出，且没有多轮 messages 的语义。
     * 硬塞进来会得到一个「看起来能用、实际语义全错」的接口——宁可现在不支持。</p>
     *
     * @throws ChatException 工作流型应用（6012）
     */
    private void requireChatApp(AppDetailVO app) {
        if ("WORKFLOW".equals(app.getAppType())) {
            throw new ChatException(ChatErrorCode.WORKFLOW_OPEN_API_UNSUPPORTED);
        }
    }

    /** RAG 检索用的查询文本：最后一条 user 消息（没有 user 消息则退回最后一条） */
    private String resolveQuery(List<OpenChatMessage> messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (ROLE_USER.equalsIgnoreCase(messages.get(i).getRole())) {
                return messages.get(i).getContent();
            }
        }
        return messages.get(messages.size() - 1).getContent();
    }

    private LlmChatRequest buildLlmRequest(LlmChatEndpoint endpoint, AppDetailVO app,
                                           OpenChatCompletionRequest request, String ragSuffix) {
        return LlmChatRequest.builder()
                .baseUrl(endpoint.baseUrl())
                .apiKey(endpoint.apiKey())
                .model(endpoint.modelName())
                .messages(buildMessages(app, request.getMessages(), ragSuffix))
                .temperature(request.getTemperature())
                .maxTokens(request.getMaxTokens())
                .build();
    }

    /**
     * 拼 prompt：应用提示词（+ RAG 资料段）+ 调用方传入的 messages（按 token 预算从最新往回裁剪）。
     *
     * <p>与内部对话的历史裁剪同构（连续窗口语义：遇到放不下的就停，不跳过它去取更旧的小消息），
     * 但不做成对对齐——历史是调用方给的，角色边界由调用方负责，服务端不擅自丢弃。
     * <b>最后一条必定保留</b>：没有它就没有可回答的问题。</p>
     */
    private List<LlmMessage> buildMessages(AppDetailVO app, List<OpenChatMessage> source, String ragSuffix) {
        String basePrompt = StringUtils.hasText(app.getPromptTemplate())
                ? app.getPromptTemplate() : DEFAULT_SYSTEM_PROMPT;
        String systemPrompt = ragSuffix == null ? basePrompt : basePrompt + "\n\n" + ragSuffix;

        List<LlmMessage> messages = new ArrayList<>();
        messages.add(LlmMessage.system(systemPrompt));

        int lastIndex = source.size() - 1;
        OpenChatMessage current = source.get(lastIndex);
        // 预算扣掉 system（含资料块）与当前输入，剩余留给历史
        int historyBudget = promptTokenBudget
                - TokenEstimator.estimateMessage(systemPrompt)
                - TokenEstimator.estimateMessage(current.getContent());

        List<LlmMessage> history = trimToBudget(source.subList(0, lastIndex), historyBudget);
        messages.addAll(history);
        messages.add(new LlmMessage(current.getRole(), current.getContent()));

        log.info("开放接口拼装 prompt: appId={}, 历史={}条, 预算={}", app.getId(), history.size(), promptTokenBudget);
        return messages;
    }

    /** 从最新往回按预算累加（连续窗口语义），保持原始顺序 */
    private List<LlmMessage> trimToBudget(List<OpenChatMessage> messages, int budget) {
        Deque<LlmMessage> kept = new ArrayDeque<>();
        int remaining = budget;
        for (int i = messages.size() - 1; i >= 0; i--) {
            OpenChatMessage message = messages.get(i);
            int cost = TokenEstimator.estimateMessage(message.getContent());
            if (cost > remaining) {
                break;
            }
            remaining -= cost;
            kept.addFirst(new LlmMessage(message.getRole(), message.getContent()));
        }
        return new ArrayList<>(kept);
    }

    // ---------- 响应侧拼装 ----------

    private OpenChatCompletionVO toCompletionVO(String completionId, int created, LlmChatEndpoint endpoint,
                                                LlmChatResponse response, LlmUsage usage,
                                                ChatRagResolver.RagOutcome rag) {
        OpenChatChoiceVO choice = new OpenChatChoiceVO();
        choice.setIndex(0);
        choice.setMessage(new OpenChatMessage(ROLE_ASSISTANT,
                response.getContent() == null ? "" : response.getContent()));
        choice.setFinishReason(response.getFinishReason() != null ? response.getFinishReason() : FINISH_STOP);

        OpenChatCompletionVO vo = new OpenChatCompletionVO();
        vo.setId(completionId);
        vo.setObject(OBJECT_COMPLETION);
        vo.setCreated(created);
        vo.setModel(endpoint.modelName());
        vo.setChoices(List.of(choice));
        vo.setUsage(toUsageVO(usage));
        vo.setReferences(chatRagResolver.buildSources(rag.context().kept()));
        vo.setRagDegraded(rag.degraded());
        vo.setRagDegradeReason(rag.degradeReason());
        return vo;
    }

    /** 首帧：角色 + 引用（含降级标记）；引用为空也要发，OpenAI 客户端靠这一帧拿到 role */
    private Map<String, Object> firstChunk(String completionId, int created, String model,
                                           ChatRagResolver.RagOutcome rag) {
        Map<String, Object> delta = new LinkedHashMap<>();
        delta.put("role", ROLE_ASSISTANT);
        delta.put("content", "");

        Map<String, Object> chunk = baseChunk(completionId, created, model, delta, null);
        chunk.put("references", chatRagResolver.buildSources(rag.context().kept()));
        chunk.put("rag_degraded", rag.degraded());
        chunk.put("rag_degrade_reason", rag.degradeReason());
        return chunk;
    }

    private Map<String, Object> contentChunk(String completionId, int created, String model, String deltaToken) {
        Map<String, Object> delta = new LinkedHashMap<>();
        delta.put("content", deltaToken);
        return baseChunk(completionId, created, model, delta, null);
    }

    /** 收尾帧：finish_reason + usage（usage 是 OpenAI 在 include_usage 时才给的字段，多给不破坏客户端） */
    private Map<String, Object> finishChunk(String completionId, int created, String model, LlmUsage usage) {
        Map<String, Object> chunk = baseChunk(completionId, created, model, new LinkedHashMap<>(), FINISH_STOP);
        chunk.put("usage", toUsageMap(usage));
        return chunk;
    }

    private Map<String, Object> baseChunk(String completionId, int created, String model,
                                          Map<String, Object> delta, String finishReason) {
        Map<String, Object> choice = new LinkedHashMap<>();
        choice.put("index", 0);
        choice.put("delta", delta);
        choice.put("finish_reason", finishReason);

        Map<String, Object> chunk = new LinkedHashMap<>();
        chunk.put("id", completionId);
        chunk.put("object", OBJECT_CHUNK);
        chunk.put("created", created);
        chunk.put("model", model);
        chunk.put("choices", List.of(choice));
        return chunk;
    }

    private OpenChatUsageVO toUsageVO(LlmUsage usage) {
        OpenChatUsageVO vo = new OpenChatUsageVO();
        vo.setPromptTokens(toInt(usage.getPromptTokens()));
        vo.setCompletionTokens(toInt(usage.getCompletionTokens()));
        vo.setTotalTokens(toInt(usage.getTotalTokens()));
        return vo;
    }

    private Map<String, Object> toUsageMap(LlmUsage usage) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("prompt_tokens", toInt(usage.getPromptTokens()));
        map.put("completion_tokens", toInt(usage.getCompletionTokens()));
        map.put("total_tokens", toInt(usage.getTotalTokens()));
        return map;
    }

    /**
     * 错误帧（OpenAI 风格的 {@code {"error":{...}}}）+ [DONE] 收尾并关闭。
     *
     * <p>流式一旦开始就无法再用 Result 表达错误（HTTP 200 早已发出），只能发错误帧——
     * 这与内部 SSE 的 error 事件同义，只是协议形态不同。</p>
     */
    private void sendError(SseEmitter emitter, ChatErrorCode errorCode, String detail) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("message", detail != null ? detail : errorCode.getMessage());
        error.put("type", "hify_error");
        error.put("code", errorCode.getCode());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", error);

        SseEmitterHelper.sendData(emitter, body);
        SseEmitterHelper.sendData(emitter, DONE_PAYLOAD);
        SseEmitterHelper.complete(emitter);
    }

    private boolean sendChunk(SseEmitter emitter, Map<String, Object> chunk) {
        return SseEmitterHelper.sendData(emitter, chunk);
    }

    /** 写 llm_call_log（价格快照，只增；llm 模块异步落库）——appId 即 API Key 归属应用，成本按此归属 */
    private void recordCallLog(AppDetailVO app, LlmChatEndpoint endpoint, String status, String errorMsg,
                               LlmUsage usage, long startMs) {
        LlmCallLogRequest record = LlmCallLogRequest.builder()
                .appId(app.getId())
                .providerId(endpoint.providerId())
                .modelId(endpoint.modelId())
                .modelName(endpoint.modelName())
                .promptTokens(usage == null ? 0L : usage.getPromptTokens())
                .completionTokens(usage == null ? 0L : usage.getCompletionTokens())
                .inputUnitPrice(endpoint.inputUnitPrice())
                .outputUnitPrice(endpoint.outputUnitPrice())
                .status(status)
                .errorMsg(errorMsg)
                .latencyMs((int) (System.currentTimeMillis() - startMs))
                .build();
        llmCallLogService.record(record);
    }

    private String newCompletionId() {
        return "chatcmpl-" + IdWorker.getId();
    }

    private int nowSeconds() {
        return (int) (System.currentTimeMillis() / 1000);
    }

    /** token 数转 int：全局 Jackson 把 Long 序列化成字符串，OpenAI 客户端要求数值 */
    private static int toInt(Long value) {
        return value == null ? 0 : value.intValue();
    }

    /** 客户端断连信号：从 onToken 抛出以中断上游读取 */
    private static final class ClientDisconnectedException extends RuntimeException {
    }
}
