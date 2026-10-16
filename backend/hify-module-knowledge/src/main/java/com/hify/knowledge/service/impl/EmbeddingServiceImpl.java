package com.hify.knowledge.service.impl;

import com.hify.knowledge.enums.KnowledgeErrorCode;
import com.hify.knowledge.exception.KnowledgeException;
import com.hify.knowledge.service.EmbeddingService;
import com.hify.llm.dto.request.LlmEmbeddingRequest;
import com.hify.llm.dto.response.LlmEmbeddingResponse;
import com.hify.llm.exception.LlmException;
import com.hify.llm.service.LlmClient;
import com.hify.llm.service.LlmEmbeddingEndpoint;
import com.hify.llm.service.ModelService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 向量化实现：复用 llm 模块的 OpenAI 兼容适配器（tech-solutions §3.5）。
 *
 * <p>批量策略：每批 {@code hify.knowledge.embedding-batch-size}（默认 10）条，
 * 单批失败重试 {@code hify.knowledge.embedding-max-retries}（默认 3）次、指数退避 500ms/1s/2s。
 * 上游单请求条数上限因供应商而异（火山方舟 embeddings 上限 10），收到 400 时自动二分拆批，
 * 并把后续批量降到上限以内，因此批量值取「够大又不踩限」即可，不必逐家调参。</p>
 *
 * <p>限流自适应：大文档会产生几十上百次上游请求，供应商按账户限流（方舟 429 AccountRateLimitExceeded）。
 * 收到 429 时把「两次请求的最小间隔」翻倍上调（500ms 起、上限 30s、只增不减）并等待重试，
 * 速率自动收敛到账户可持续的水平，不需要预先知道限流阈值。</p>
 *
 * <p>维度校验：返回维度必须等于 {@code hify.knowledge.embedding-dimension}（默认 2048，
 * 与 {@code kb_segment.embedding vector(2048)} 对齐）；不符直接报
 * {@link KnowledgeErrorCode#EMBEDDING_DIMENSION_MISMATCH}，不重试（重试也不会变）。</p>
 */
@Slf4j
@Service
public class EmbeddingServiceImpl implements EmbeddingService {

    /** 限流退避后请求间隔的下限 / 上限（毫秒） */
    private static final long MIN_REQUEST_INTERVAL_MS = 500L;
    private static final long MAX_REQUEST_INTERVAL_MS = 30_000L;

    /** 被 429 限流后最多「上调间隔 + 等待重试」的次数（不占用 embedding-max-retries 的次数） */
    private static final int RATE_LIMIT_MAX_ATTEMPTS = 6;

    private final ModelService modelService;
    private final LlmClient llmClient;
    private final int maxRetries;
    private final int dimension;

    /**
     * 当前生效的批量条数：初始为配置值，被上游 400 拒绝后只降不升。
     * 多文档并发处理时只会更保守，无竞态风险（{@code volatile} 保证可见性）。
     */
    private volatile int effectiveBatchSize;

    /** 两次上游请求的最小间隔（毫秒）：初始 0（不限速），被 429 后只增不减 */
    private volatile long requestIntervalMs = 0L;

    /** 上次请求发起时刻，与 {@link #requestIntervalMs} 配合做节流 */
    private long lastRequestAt = 0L;

    /** 节流闸门：多文档并发时按同一节奏请求上游，避免速率叠加 */
    private final Object throttleLock = new Object();

    public EmbeddingServiceImpl(ModelService modelService, LlmClient llmClient,
                                @Value("${hify.knowledge.embedding-batch-size:10}") int batchSize,
                                @Value("${hify.knowledge.embedding-max-retries:3}") int maxRetries,
                                @Value("${hify.knowledge.embedding-dimension:2048}") int dimension) {
        this.modelService = modelService;
        this.llmClient = llmClient;
        // 配置值最小为 1，否则分片循环步长为 0 会死循环
        this.effectiveBatchSize = Math.max(1, batchSize);
        this.maxRetries = maxRetries;
        this.dimension = dimension;
    }

    @Override
    public float[] embedOne(Long embeddingModelId, String text) {
        List<float[]> vectors = embedBatch(embeddingModelId, List.of(text));
        if (vectors.isEmpty()) {
            throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_FAILED, "向量化无返回结果");
        }
        return vectors.get(0);
    }

    @Override
    public List<float[]> embedBatch(Long embeddingModelId, List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        LlmEmbeddingEndpoint endpoint = resolveEndpoint(embeddingModelId);
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (int offset = 0; offset < texts.size(); offset += effectiveBatchSize) {
            List<String> batch = texts.subList(offset, Math.min(texts.size(), offset + effectiveBatchSize));
            vectors.addAll(embedBatchWithRetry(endpoint, batch));
        }
        log.info("向量化完成: model={}, 条数={}, 批大小={}", endpoint.modelName(), texts.size(), effectiveBatchSize);
        return vectors;
    }

    private List<float[]> embedBatchWithRetry(LlmEmbeddingEndpoint endpoint, List<String> batch) {
        LlmEmbeddingRequest request = LlmEmbeddingRequest.builder()
                .baseUrl(endpoint.baseUrl())
                .apiKey(endpoint.apiKey())
                .model(endpoint.modelName())
                .input(new ArrayList<>(batch))
                .build();
        Exception lastError = null;
        int attempt = 0;
        int rateLimitAttempt = 0;
        while (attempt < maxRetries && rateLimitAttempt < RATE_LIMIT_MAX_ATTEMPTS) {
            throttle();
            try {
                return validate(llmClient.embed(request), batch.size(), endpoint);
            } catch (KnowledgeException e) {
                throw e;    // 维度不符等配置类错误重试无意义
            } catch (Exception e) {
                // 400 是请求参数问题，同样参数重试必然再失败：多条的拆半重下，单条的直接失败
                if (isBadRequest(e)) {
                    if (batch.size() > 1) {
                        return splitAndEmbed(endpoint, batch, e);
                    }
                    throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_FAILED,
                            "向量化失败（上游拒绝该条输入）: " + e.getMessage(), e);
                }
                // 429 是账户级限流：不占用普通重试次数，改为「上调请求间隔 + 等待」，让速率自适应收敛
                if (isRateLimited(e)) {
                    lastError = e;
                    rateLimitAttempt++;
                    long interval = raiseRequestInterval();
                    log.warn("向量化被上游限流（第 {}/{} 次），请求间隔上调至 {} ms: model={}, 批量={}",
                            rateLimitAttempt, RATE_LIMIT_MAX_ATTEMPTS, interval, endpoint.modelName(), batch.size());
                    sleep(interval);
                    continue;
                }
                attempt++;
                lastError = e;
                log.warn("向量化失败（第 {}/{} 次）: model={}, 批量={}, 原因={}",
                        attempt, maxRetries, endpoint.modelName(), batch.size(), e.getMessage());
                if (attempt < maxRetries) {
                    sleepBackoff(attempt);
                }
            }
        }
        throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_FAILED,
                "向量化失败（已重试 " + maxRetries + " 次、限流退避 " + rateLimitAttempt + " 次）: "
                        + (lastError == null ? "未知错误" : lastError.getMessage()), lastError);
    }

    /**
     * 拆半递归重下：上游单请求条数上限（如方舟 embeddings「max 10, got 32」）因供应商而异，
     * 二分到上限以内即可，无需按供应商配置批量值。两半各自走重试，顺序与结果条数不变。
     */
    private List<float[]> splitAndEmbed(LlmEmbeddingEndpoint endpoint, List<String> batch, Exception cause) {
        int mid = batch.size() / 2;
        // 记住缩小的批量：后续批次直接用新值，不必每批都再探一次上限
        effectiveBatchSize = Math.max(1, Math.min(effectiveBatchSize, mid));
        log.warn("向量化批量被上游拒绝（{}），拆半重试: {} 条 -> {} + {} 条，后续批量降为 {}",
                cause.getMessage(), batch.size(), mid, batch.size() - mid, effectiveBatchSize);
        List<float[]> vectors = new ArrayList<>(batch.size());
        vectors.addAll(embedBatchWithRetry(endpoint, batch.subList(0, mid)));
        vectors.addAll(embedBatchWithRetry(endpoint, batch.subList(mid, batch.size())));
        return vectors;
    }

    /** 上游是否返回 400（适配器的错误描述统一为「HTTP {status}: {body}」） */
    private boolean isBadRequest(Exception e) {
        return e instanceof LlmException && e.getMessage() != null && e.getMessage().startsWith("HTTP 400");
    }

    /** 上游是否返回 429（账户级限流，如方舟 AccountRateLimitExceeded） */
    private boolean isRateLimited(Exception e) {
        return e instanceof LlmException && e.getMessage() != null && e.getMessage().startsWith("HTTP 429");
    }

    /** 请求前的节流：按当前生效的间隔串行化对上游的请求（多文档并发时按同一节奏，不叠加速率） */
    private void throttle() {
        long interval = requestIntervalMs;
        if (interval <= 0) {
            return;
        }
        synchronized (throttleLock) {
            long wait = lastRequestAt + interval - System.currentTimeMillis();
            if (wait > 0) {
                sleep(wait);
            }
            lastRequestAt = System.currentTimeMillis();
        }
    }

    /** 被限流后上调请求间隔：翻倍，下限 500ms、上限 30s；只增不减（重启后重新自适应） */
    private long raiseRequestInterval() {
        long next = Math.min(Math.max(requestIntervalMs * 2, MIN_REQUEST_INTERVAL_MS), MAX_REQUEST_INTERVAL_MS);
        requestIntervalMs = next;
        return next;
    }

    /** 睡眠（节流与限流退避共用）；被中断则恢复中断位并抛业务异常 */
    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_FAILED, "向量化被中断", e);
        }
    }

    /** 校验条数与维度；维度不符抛 4015 */
    private List<float[]> validate(LlmEmbeddingResponse response, int expectedCount, LlmEmbeddingEndpoint endpoint) {
        List<float[]> embeddings = response == null ? null : response.getEmbeddings();
        int actualCount = embeddings == null ? 0 : embeddings.size();
        if (actualCount != expectedCount) {
            throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_FAILED,
                    "向量化返回条数与输入不一致: 期望 " + expectedCount + " 条, 实际 " + actualCount + " 条");
        }
        for (float[] vector : embeddings) {
            int actualDimension = vector == null ? 0 : vector.length;
            if (actualDimension != dimension) {
                throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_DIMENSION_MISMATCH,
                        "向量维度与库表不符: 模型 " + endpoint.modelName() + " 返回 " + actualDimension
                                + " 维, 而 kb_segment.embedding 为 " + dimension + " 维（换模型需重建索引并重嵌入）");
            }
        }
        return embeddings;
    }

    /** 解析端点；llm 侧异常统一收敛为 4004（不把 llm 错误码透给知识库调用方） */
    private LlmEmbeddingEndpoint resolveEndpoint(Long embeddingModelId) {
        if (embeddingModelId == null) {
            throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_MODEL_NOT_CONFIGURED);
        }
        try {
            return modelService.resolveEmbeddingEndpoint(embeddingModelId);
        } catch (KnowledgeException e) {
            throw e;
        } catch (Exception e) {
            throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_MODEL_UNAVAILABLE,
                    "向量化模型不可用: " + e.getMessage(), e);
        }
    }

    private void sleepBackoff(int attempt) {
        sleep(500L * (1L << (attempt - 1)));
    }
}
