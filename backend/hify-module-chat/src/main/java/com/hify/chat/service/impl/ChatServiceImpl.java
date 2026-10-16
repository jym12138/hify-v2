package com.hify.chat.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.chat.domain.ChatMessage;
import com.hify.chat.domain.ChatMessageReference;
import com.hify.chat.domain.Conversation;
import com.hify.chat.dto.request.ChatStreamRequest;
import com.hify.chat.dto.request.ConversationQuery;
import com.hify.chat.dto.response.ChatMessageReferenceVO;
import com.hify.chat.dto.response.ChatMessageVO;
import com.hify.chat.dto.response.ConversationVO;
import com.hify.chat.enums.ChatErrorCode;
import com.hify.chat.exception.ChatException;
import com.hify.chat.mapper.ChatMessageMapper;
import com.hify.chat.mapper.ChatMessageReferenceMapper;
import com.hify.chat.mapper.ConversationMapper;
import com.hify.chat.service.ChatAppResolver;
import com.hify.chat.service.ChatRagResolver;
import com.hify.chat.service.ChatService;
import com.hify.chat.service.ChatTurnService;
import com.hify.chat.service.RagContextBuilder;
import com.hify.chat.service.WorkflowChatResolver;
import com.hify.chat.service.WorkflowChatStreamer;
import com.hify.common.result.PageResult;
import com.hify.common.util.TokenEstimator;
import com.hify.framework.sse.SseEmitterHelper;
import com.hify.framework.sse.SseEvent;
import com.hify.knowledge.service.RetrievalHit;
import com.hify.llm.dto.request.LlmCallLogRequest;
import com.hify.llm.dto.request.LlmChatRequest;
import com.hify.llm.dto.request.LlmMessage;
import com.hify.llm.dto.response.LlmUsage;
import com.hify.llm.service.LlmCallLogService;
import com.hify.llm.service.LlmChatEndpoint;
import com.hify.llm.service.LlmClient;
import com.hify.llm.service.ModelService;
import com.hify.system.dto.response.AppDetailVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Collectors;

/**
 * 对话业务实现。
 *
 * <p>链路（tech-solutions 1.5）：校验应用/会话 → 落用户消息 → 返回 SseEmitter + meta（Tomcat 线程立即释放）
 * → llmExecutor 线程内【RAG 检索 → 拼 prompt（系统提示词 + 资料块 + 最近历史 + 当前输入）→ 发 reference
 * → 流式读取上游并逐 token 透传】→ onComplete 落 assistant 消息 + 引用快照 + llm_call_log 价格快照。</p>
 *
 * <p><b>检索为什么在 llmExecutor 线程内</b>：写库前置（{@link ChatTurnService#prepare}）自带事务且先返回，
 * 若在写库方法内同步检索，事务会横跨一次外部 embedding HTTP 调用（Hikari 池仅 10 连接），且检索失败会
 * 回滚掉用户刚发的消息。放到线程里时事务已提交，检索天然在事务外，且 meta 首帧立即返回、
 * 前端能显示「正在检索知识库」。</p>
 *
 * <p><b>工作流型应用</b>（{@code app_type = WORKFLOW}）：不解析模型端点，改为校验「已发布」后交给
 * {@link WorkflowChatStreamer} 触发一次运行并透传节点进度；见 {@link WorkflowChatResolver}。</p>
 *
 * <p>客户端断连：send 失败即抛 {@link ClientDisconnectedException}，适配器捕获后走 onError，
 * try-with-resources 关闭上游流，线程释放、不再浪费 token（tech-solutions 1.6）。</p>
 */
@Slf4j
@Service
public class ChatServiceImpl extends ServiceImpl<ConversationMapper, Conversation> implements ChatService {

    /** 历史回看条数上限（先取最近这么多条，再按 token 预算裁剪） */
    private static final int HISTORY_FETCH_LIMIT = 40;

    /** 未配置提示词时的默认系统提示词 */
    private static final String DEFAULT_SYSTEM_PROMPT = "你是一个乐于助人的 AI 助手，请用简洁准确的语言回答问题。";

    /** 应用类型：工作流型（与 system 模块的 AppTypeEnum 同名字面量；跨模块只允许 import service + dto） */
    private static final String APP_TYPE_WORKFLOW = "WORKFLOW";

    private final ModelService modelService;
    private final LlmClient llmClient;
    private final LlmCallLogService llmCallLogService;
    private final ChatMessageMapper chatMessageMapper;
    private final ChatMessageReferenceMapper referenceMapper;
    private final ThreadPoolTaskExecutor llmExecutor;
    private final ChatAppResolver chatAppResolver;
    private final ChatRagResolver chatRagResolver;
    private final ChatTurnService chatTurnService;
    private final WorkflowChatResolver workflowChatResolver;
    private final WorkflowChatStreamer workflowChatStreamer;

    /** 整段 prompt（system + 历史 + 当前输入）的 token 预算，超出即从最旧历史开始裁掉 */
    private final int promptTokenBudget;

    public ChatServiceImpl(ModelService modelService, LlmClient llmClient,
                           LlmCallLogService llmCallLogService, ChatMessageMapper chatMessageMapper,
                           ChatMessageReferenceMapper referenceMapper,
                           @Qualifier("llmExecutor") ThreadPoolTaskExecutor llmExecutor,
                           ChatAppResolver chatAppResolver, ChatRagResolver chatRagResolver,
                           ChatTurnService chatTurnService, WorkflowChatResolver workflowChatResolver,
                           WorkflowChatStreamer workflowChatStreamer,
                           @Value("${hify.chat.prompt-token-budget:4000}") int promptTokenBudget) {
        this.modelService = modelService;
        this.llmClient = llmClient;
        this.llmCallLogService = llmCallLogService;
        this.chatMessageMapper = chatMessageMapper;
        this.referenceMapper = referenceMapper;
        this.llmExecutor = llmExecutor;
        this.chatAppResolver = chatAppResolver;
        this.chatRagResolver = chatRagResolver;
        this.chatTurnService = chatTurnService;
        this.workflowChatResolver = workflowChatResolver;
        this.workflowChatStreamer = workflowChatStreamer;
        this.promptTokenBudget = promptTokenBudget;
    }

    @Override
    public PageResult<ConversationVO> pageConversations(ConversationQuery query) {
        int page = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : query.getPageSize();
        Long userId = StpUtil.getLoginIdAsLong();

        LambdaQueryWrapper<Conversation> wrapper = new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getUserId, userId)
                .eq(Conversation::getAppId, query.getAppId())
                .orderByDesc(Conversation::getUpdateTime);

        Page<Conversation> result = page(new Page<>(page, pageSize), wrapper);
        List<ConversationVO> list = result.getRecords().stream().map(this::toConversationVO).toList();
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ConversationVO createConversation(Long appId) {
        AppDetailVO app = chatAppResolver.requireEnabledApp(appId);
        // 只有对话型应用要求配模型；工作流型应用的前置条件是「已发布的工作流」，在发消息时才校验
        if (!APP_TYPE_WORKFLOW.equals(app.getAppType())) {
            chatAppResolver.requireChatModel(app);
        }
        Conversation conversation = new Conversation();
        conversation.setAppId(appId);
        conversation.setUserId(StpUtil.getLoginIdAsLong());
        conversation.setTitle("新会话");
        save(conversation);
        return toConversationVO(conversation);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteConversation(Long id) {
        Conversation conversation = getOwnConversation(id);
        removeById(conversation.getId());
        log.info("删除会话: id={}, userId={}", conversation.getId(), conversation.getUserId());
    }

    @Override
    public PageResult<ChatMessageVO> pageMessages(Long conversationId, Integer pageNo, Integer pageSize) {
        Conversation conversation = getOwnConversation(conversationId);
        int page = (pageNo == null || pageNo < 1) ? 1 : pageNo;
        int size = (pageSize == null || pageSize < 1) ? 100 : pageSize;

        LambdaQueryWrapper<ChatMessage> wrapper = new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getConversationId, conversation.getId())
                .in(ChatMessage::getRole, "user", "assistant")
                .orderByAsc(ChatMessage::getId);
        Page<ChatMessage> result = chatMessageMapper.selectPage(new Page<>(page, size), wrapper);
        List<ChatMessage> records = result.getRecords();
        // 引用快照按消息 id 一次性批量取（避免逐条查的 N+1）
        Map<Long, List<ChatMessageReferenceVO>> referenceMap = loadReferences(records);
        List<ChatMessageVO> list = records.stream()
                .map(m -> toMessageVO(m, referenceMap.get(m.getId())))
                .toList();
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    /**
     * {@inheritDoc}
     *
     * <p><b>本方法刻意不带 {@code @Transactional}</b>：工作流型应用要在用户消息落库<b>提交之后</b>
     * 才启动运行（详见 {@link ChatTurnService}），写库前置统一交给它的 {@code prepare}。</p>
     */
    @Override
    public SseEmitter streamChat(ChatStreamRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        AppDetailVO app = chatAppResolver.requireEnabledApp(request.getAppId());

        // 工作流型：先过「已发布」的闸再写库——失败时不该留下会话和用户消息（早失败）
        if (APP_TYPE_WORKFLOW.equals(app.getAppType())) {
            WorkflowChatResolver.PublishedWorkflow workflow = workflowChatResolver.requirePublished(app);
            ChatTurnService.Turn turn = chatTurnService.prepare(app.getId(), userId,
                    request.getConversationId(), request.getMessage());
            // prepare 已提交：引擎线程能看到这条实例行，终态收尾才落得下去
            return workflowChatStreamer.stream(app, turn.conversation(), turn.userMessage(), workflow);
        }

        chatAppResolver.requireChatModel(app);
        ChatTurnService.Turn turn = chatTurnService.prepare(app.getId(), userId,
                request.getConversationId(), request.getMessage());
        Conversation conversation = turn.conversation();
        ChatMessage userMessage = turn.userMessage();

        // 解析调用端点（RAG 检索与拼 prompt 都放 llmExecutor 线程里做，见类注释）
        LlmChatEndpoint endpoint = modelService.resolveChatEndpoint(Long.valueOf(app.getModelId()));

        // SSE：先吐 meta，再把「检索 → 拼 prompt → 流式读取」丢进 llmExecutor（不占 Tomcat 线程）
        SseEmitter emitter = SseEmitterHelper.createEmitter();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("conversationId", String.valueOf(conversation.getId()));
        meta.put("model", endpoint.modelName());
        meta.put("ragEnabled", chatAppResolver.ragEnabled(app));
        if (!SseEmitterHelper.send(emitter, SseEvent.meta(meta))) {
            SseEmitterHelper.complete(emitter);
            return emitter;
        }

        StreamContext ctx = new StreamContext(app, conversation, userMessage, endpoint);

        try {
            llmExecutor.submit(() -> doStream(ctx, emitter));
        } catch (RejectedExecutionException e) {
            log.warn("LLM 流式线程池已满: appId={}", request.getAppId());
            SseEmitterHelper.send(emitter, SseEvent.error(ChatErrorCode.STREAM_BUSY.getCode(), ChatErrorCode.STREAM_BUSY.getMessage()));
            SseEmitterHelper.complete(emitter);
        }
        return emitter;
    }

    // ---------- 流式执行（llmExecutor 线程） ----------

    private void doStream(StreamContext ctx, SseEmitter emitter) {
        long startMs = System.currentTimeMillis();
        StringBuilder answer = new StringBuilder();

        // ① RAG 检索 + ② 拼 prompt（含发 reference 事件）——这两步失败直接终止本轮，尚未产生任何 token
        final RagContextBuilder.RagContext rag;
        final LlmChatRequest llmRequest;
        try {
            rag = resolveRagContext(ctx, emitter);
            llmRequest = buildLlmRequest(ctx, rag.systemSuffix());
        } catch (Exception e) {
            log.error("检索或拼 prompt 失败: conversationId={}", ctx.conversation().getId(), e);
            SseEmitterHelper.send(emitter, SseEvent.error(ChatErrorCode.STREAM_ERROR.getCode(),
                    ChatErrorCode.STREAM_ERROR.getMessage()));
            SseEmitterHelper.complete(emitter);
            recordCallLog(ctx, "FAILED", e.getMessage(), null, startMs);
            return;
        }

        try {
            llmClient.streamChat(llmRequest, new com.hify.llm.service.StreamCallback() {
                @Override
                public void onToken(String deltaToken) {
                    answer.append(deltaToken);
                    // 断连即抛异常中断上游读取（适配器捕获 → onError，try-with-resources 关流）
                    if (!SseEmitterHelper.send(emitter, SseEvent.token(deltaToken))) {
                        throw new ClientDisconnectedException();
                    }
                }

                @Override
                public void onComplete(LlmUsage usage) {
                    LlmUsage u = usage == null ? new LlmUsage() : usage;
                    SseEmitterHelper.send(emitter, SseEvent.usage(u));
                    SseEmitterHelper.send(emitter, SseEvent.done());
                    SseEmitterHelper.complete(emitter);
                    // 落 assistant 消息 + 引用快照 + 调用日志（价格快照）
                    saveAssistantMessage(ctx, answer.toString(), u.getPromptTokens(), u.getCompletionTokens(),
                            rag.kept());
                    recordCallLog(ctx, "SUCCESS", null, u, startMs);
                }

                @Override
                public void onError(Throwable t) {
                    if (t instanceof ClientDisconnectedException) {
                        // 客户端断连：不回 error 事件（对端已不在），仅记日志
                        log.info("客户端断连，停止上游读取: conversationId={}", ctx.conversation().getId());
                        recordCallLog(ctx, "FAILED", "client_disconnected", null, startMs);
                        SseEmitterHelper.complete(emitter);
                        return;
                    }
                    log.error("模型流式输出出错: conversationId={}", ctx.conversation().getId(), t);
                    String message = t.getMessage() != null ? t.getMessage() : ChatErrorCode.STREAM_ERROR.getMessage();
                    SseEmitterHelper.send(emitter, SseEvent.error(ChatErrorCode.STREAM_ERROR.getCode(), message));
                    SseEmitterHelper.complete(emitter);
                    // 已产出部分内容也保留，便于前端展示半截回答（引用快照同步落，保证回显一致）
                    if (!answer.isEmpty()) {
                        saveAssistantMessage(ctx, answer.toString(), 0L, 0L, rag.kept());
                    }
                    recordCallLog(ctx, "FAILED", message, null, startMs);
                }
            });
        } catch (Exception e) {
            // 提交后同步异常兜底（理论上适配器已全量回调 onError）
            log.error("流式调用未捕获异常: conversationId={}", ctx.conversation().getId(), e);
            SseEmitterHelper.send(emitter, SseEvent.error(ChatErrorCode.STREAM_ERROR.getCode(), ChatErrorCode.STREAM_ERROR.getMessage()));
            SseEmitterHelper.complete(emitter);
            recordCallLog(ctx, "FAILED", e.getMessage(), null, startMs);
        }
    }

    // ---------- RAG 检索 ----------

    /**
     * 检索 + 预算裁剪 + 发 reference 事件。
     *
     * <p>检索与降级语义在 {@link ChatRagResolver}（与开放接口共用一份），这里只负责
     * 「怎么把结果告诉前端」——meta 之后、首个 token 之前发 reference 事件，前端据此渲染角标；
     * 未绑知识库时连事件都不发（不启用 RAG 与「检索了但没命中」对前端是两种状态）。</p>
     */
    private RagContextBuilder.RagContext resolveRagContext(StreamContext ctx, SseEmitter emitter) {
        if (!chatAppResolver.ragEnabled(ctx.app())) {
            return RagContextBuilder.RagContext.EMPTY;   // 未绑知识库：不启用 RAG，不发 reference 事件
        }

        ChatRagResolver.RagOutcome outcome = chatRagResolver.resolve(ctx.app().getKbIds(),
                ctx.userMessage().getContent());
        SseEmitterHelper.send(emitter, SseEvent.reference(
                buildReferencePayload(outcome.context().kept(), outcome.degradeReason())));
        return outcome.context();
    }

    /**
     * 引用事件载荷。
     *
     * <p>不带块正文：5 块正文约 2~3KB 会拖大首帧，前端点击角标时从消息接口取快照即可
     * （快照本就落库）。id 一律转字符串，与 {@code meta.conversationId} 一致（前端按字符串处理 Long）。</p>
     */
    private Map<String, Object> buildReferencePayload(List<RetrievalHit> hits, String degradeReason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sources", chatRagResolver.buildSources(hits));
        if (degradeReason != null) {
            payload.put("degraded", true);
            payload.put("reason", degradeReason);
        }
        return payload;
    }

    // ---------- 内部工具 ----------

    /** 查当前用户会话，不存在或不归属抛 6001（实现挪到 {@link ChatTurnService}，与对话前置写入同一处口径） */
    private Conversation getOwnConversation(Long id) {
        return chatTurnService.requireOwnConversation(id, StpUtil.getLoginIdAsLong());
    }

    /**
     * 拼 prompt：应用提示词（+ RAG 资料段）+ 最近历史（token 预算内）+ 当前输入。
     *
     * <p>历史裁剪（2026-10-13 调整，替代原「固定 10 轮」）：先取最近 {@link #HISTORY_FETCH_LIMIT} 条，
     * 再从最新往回按 token 预算累加（{@link #promptTokenBudget} 扣掉 system 与当前输入），
     * 超预算即停；随后做成对对齐——丢弃开头孤立的 assistant（提问已被截掉）与结尾孤立的 user
     * （上一轮失败/断连未落 assistant，留着会诱导模型去回答旧问题）。</p>
     *
     * <p>RAG 资料段（{@code ragSuffix}，由 {@link RagContextBuilder} 按预算裁剪并编号）拼进 system 之后：
     * 资料已占用的 token 从历史预算里扣掉，避免「资料 + 历史」双双超限。</p>
     *
     * @param ragSuffix RAG 指令与资料块；null 表示未启用 RAG 或无命中（system 保持原样）
     */
    private List<LlmMessage> buildMessages(AppDetailVO app, ChatMessage currentUserMessage, String ragSuffix) {
        String basePrompt = StringUtils.hasText(app.getPromptTemplate())
                ? app.getPromptTemplate() : DEFAULT_SYSTEM_PROMPT;
        String systemPrompt = ragSuffix == null ? basePrompt : basePrompt + "\n\n" + ragSuffix;

        int totalEstimate = TokenEstimator.estimateMessage(systemPrompt);
        List<LlmMessage> messages = new ArrayList<>();
        messages.add(LlmMessage.system(systemPrompt));

        // 预算扣掉 system（含资料块）与当前输入，剩余留给历史
        int historyBudget = promptTokenBudget
                - TokenEstimator.estimateMessage(systemPrompt)
                - TokenEstimator.estimateMessage(currentUserMessage.getContent());

        List<ChatMessage> history = loadHistoryWithinBudget(currentUserMessage, historyBudget);
        for (ChatMessage m : history) {
            messages.add(new LlmMessage(m.getRole(), m.getContent()));
            totalEstimate += TokenEstimator.estimateMessage(m.getContent());
        }
        messages.add(LlmMessage.user(currentUserMessage.getContent()));
        totalEstimate += TokenEstimator.estimateMessage(currentUserMessage.getContent());

        log.info("拼装 prompt: conversationId={}, 历史={}条, 估算={}tokens（预算 {}）",
                currentUserMessage.getConversationId(), history.size(), totalEstimate, promptTokenBudget);
        return messages;
    }

    /** 取预算内的最近历史（查库 + {@link #trimHistory} 裁剪） */
    private List<ChatMessage> loadHistoryWithinBudget(ChatMessage currentUserMessage, int historyBudget) {
        LambdaQueryWrapper<ChatMessage> wrapper = new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getConversationId, currentUserMessage.getConversationId())
                .ne(ChatMessage::getId, currentUserMessage.getId())   // 排除刚落库的当前消息
                .in(ChatMessage::getRole, "user", "assistant")
                .orderByDesc(ChatMessage::getId)
                .last("LIMIT " + HISTORY_FETCH_LIMIT);
        return trimHistory(chatMessageMapper.selectList(wrapper), historyBudget);
    }

    /**
     * 历史裁剪（纯函数，与存储解耦）：{@code newestFirst} 为「最新在前」的历史，
     * 返回预算内、成对对齐、时间正序的列表。
     *
     * <p>累加是「连续窗口」语义：遇到第一条放不下的消息即停止，不跳过它去取更旧的小消息——
     * 否则历史会出现断裂，模型反而更难理解上下文。</p>
     */
    static List<ChatMessage> trimHistory(List<ChatMessage> newestFirst, int budget) {
        Deque<ChatMessage> kept = new ArrayDeque<>();
        int remaining = budget;
        for (ChatMessage m : newestFirst) {
            int cost = TokenEstimator.estimateMessage(m.getContent());
            if (cost > remaining) {
                break;
            }
            remaining -= cost;
            kept.addFirst(m);
        }

        // 成对对齐：开头必须是 user，孤立的 assistant 回答直接丢弃
        while (!kept.isEmpty() && !"user".equals(kept.peekFirst().getRole())) {
            kept.removeFirst();
        }
        // 结尾孤立的 user（该轮没有 assistant 回复）：丢弃，避免模型去回答旧问题
        while (!kept.isEmpty() && "user".equals(kept.peekLast().getRole())) {
            kept.removeLast();
        }
        return new ArrayList<>(kept);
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

    /** 按已解析的端点与上下文构造 LLM 请求 */
    private LlmChatRequest buildLlmRequest(StreamContext ctx, String ragSuffix) {
        return LlmChatRequest.builder()
                .baseUrl(ctx.endpoint().baseUrl())
                .apiKey(ctx.endpoint().apiKey())
                .model(ctx.endpoint().modelName())
                .messages(buildMessages(ctx.app(), ctx.userMessage(), ragSuffix))
                .build();
    }

    /** 落 assistant 消息 + 引用快照（两者必须同源：前端角标按 refIndex 匹配快照列表） */
    private void saveAssistantMessage(StreamContext ctx, String content, Long promptTokens,
                                      Long completionTokens, List<RetrievalHit> hits) {
        ChatMessage assistant = saveMessage(ctx.conversation().getId(), "assistant", content,
                promptTokens, completionTokens);
        saveReferences(assistant.getId(), hits);
    }

    /**
     * 批量落引用快照（只增；编号即 {@code hits} 顺序）。
     *
     * <p>自定义 XML 批量插入不走 MyBatis-Plus 的主键分配与公共字段填充，
     * id / createTime 在此显式赋值（同 kb_segment 批量插入的约定）。</p>
     */
    private void saveReferences(Long messageId, List<RetrievalHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        List<ChatMessageReference> rows = new ArrayList<>(hits.size());
        for (int i = 0; i < hits.size(); i++) {
            RetrievalHit hit = hits.get(i);
            ChatMessageReference row = new ChatMessageReference();
            row.setId(IdWorker.getId());
            row.setMessageId(messageId);
            row.setRefIndex(i + 1);
            row.setSegmentId(hit.segmentId());
            row.setKbId(hit.kbId());
            row.setDocumentId(hit.documentId());
            row.setDocumentName(hit.documentName());
            row.setTitlePath(hit.titlePath());
            row.setChunkIndex(hit.chunkIndex());
            row.setScore(hit.score());
            row.setChunkContentSnapshot(hit.content());
            row.setCreateTime(now);
            rows.add(row);
        }
        referenceMapper.insertBatch(rows);
    }

    /** 写 llm_call_log（价格快照，只增；llm 模块异步落库） */
    private void recordCallLog(StreamContext ctx, String status, String errorMsg, LlmUsage usage, long startMs) {
        LlmCallLogRequest record = LlmCallLogRequest.builder()
                .appId(ctx.app().getId())
                .providerId(ctx.endpoint().providerId())
                .modelId(ctx.endpoint().modelId())
                .modelName(ctx.endpoint().modelName())
                .promptTokens(usage == null ? 0L : usage.getPromptTokens())
                .completionTokens(usage == null ? 0L : usage.getCompletionTokens())
                .inputUnitPrice(ctx.endpoint().inputUnitPrice())
                .outputUnitPrice(ctx.endpoint().outputUnitPrice())
                .status(status)
                .errorMsg(errorMsg)
                .latencyMs((int) (System.currentTimeMillis() - startMs))
                .build();
        llmCallLogService.record(record);
    }

    private ConversationVO toConversationVO(Conversation conversation) {
        ConversationVO vo = new ConversationVO();
        vo.setId(conversation.getId());
        vo.setAppId(conversation.getAppId());
        vo.setTitle(conversation.getTitle());
        vo.setCreateTime(conversation.getCreateTime());
        vo.setUpdateTime(conversation.getUpdateTime());
        return vo;
    }

    private ChatMessageVO toMessageVO(ChatMessage message, List<ChatMessageReferenceVO> references) {
        ChatMessageVO vo = new ChatMessageVO();
        vo.setId(message.getId());
        vo.setConversationId(message.getConversationId());
        vo.setRole(message.getRole());
        vo.setContent(message.getContent());
        vo.setPromptTokens(message.getPromptTokens());
        vo.setCompletionTokens(message.getCompletionTokens());
        vo.setReferences(references);
        vo.setWfInstanceId(message.getWfInstanceId());
        vo.setCreateTime(message.getCreateTime());
        return vo;
    }

    /** 按消息 id 批量取引用快照，按 refIndex 升序分组（无引用的消息不出现在 map 中） */
    private Map<Long, List<ChatMessageReferenceVO>> loadReferences(List<ChatMessage> messages) {
        if (messages.isEmpty()) {
            return Map.of();
        }
        List<Long> messageIds = messages.stream().map(ChatMessage::getId).toList();
        List<ChatMessageReference> rows = referenceMapper.selectList(
                new LambdaQueryWrapper<ChatMessageReference>()
                        .in(ChatMessageReference::getMessageId, messageIds)
                        .orderByAsc(ChatMessageReference::getMessageId)
                        .orderByAsc(ChatMessageReference::getRefIndex));
        return rows.stream().collect(Collectors.groupingBy(ChatMessageReference::getMessageId,
                LinkedHashMap::new, Collectors.mapping(this::toReferenceVO, Collectors.toList())));
    }

    private ChatMessageReferenceVO toReferenceVO(ChatMessageReference reference) {
        ChatMessageReferenceVO vo = new ChatMessageReferenceVO();
        vo.setRefIndex(reference.getRefIndex());
        vo.setSegmentId(reference.getSegmentId());
        vo.setKbId(reference.getKbId());
        vo.setDocumentId(reference.getDocumentId());
        vo.setDocumentName(reference.getDocumentName());
        vo.setTitlePath(reference.getTitlePath());
        vo.setChunkIndex(reference.getChunkIndex());
        vo.setScore(reference.getScore());
        vo.setContent(reference.getChunkContentSnapshot());
        return vo;
    }

    /** 一次流式调用的上下文（避免参数列表过长） */
    private record StreamContext(AppDetailVO app, Conversation conversation,
                                 ChatMessage userMessage, LlmChatEndpoint endpoint) {
    }

    /** 客户端断连信号：从 onToken 抛出以中断上游读取 */
    private static final class ClientDisconnectedException extends RuntimeException {
    }
}
