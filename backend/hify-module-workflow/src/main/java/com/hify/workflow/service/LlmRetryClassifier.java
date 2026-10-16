package com.hify.workflow.service;

import com.hify.llm.enums.LlmErrorCode;
import com.hify.llm.exception.LlmException;
import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.exception.WorkflowNodeRetryableException;

/**
 * 把 LLM 调用失败按「重试有没有用」分类（引擎只重试 {@link WorkflowNodeRetryableException}）。
 *
 * <p>判断依据是 {@link LlmErrorCode} 加 {@link LlmException#getHttpStatus()}：</p>
 * <ul>
 *   <li>{@code CONNECTION_ERROR} —— <b>可重试</b>。连接被拒 / DNS 失败 / 请求超时（JDK 的
 *       {@code HttpTimeoutException} 是 {@code IOException} 子类，也落在这里），换个时机可能就好了。</li>
 *   <li>{@code HTTP_ERROR} 且 429 / 5xx —— <b>可重试</b>。限流与服务端抖动，退避后重试是标准解法。</li>
 *   <li>{@code HTTP_ERROR} 其余（400/401/403/404…）—— 不可重试。请求本身有问题（key 错、模型名错、
 *       参数错），重试必然再失败。</li>
 *   <li>{@code TIMEOUT} —— 不可重试。这个码实际只在<b>线程被中断</b>时产生
 *       （见 {@code OpenAiCompatibleClient#send}），不是网络超时；中断标志已置位，再调一次只会再被中断。</li>
 *   <li>{@code RESPONSE_PARSE_ERROR} —— 不可重试。模型返回的不是合法 JSON，重试改变不了对方的输出。</li>
 *   <li>{@code MODEL_*} / {@code PROVIDER_*} 等 —— 不可重试，确定性配置错误。</li>
 * </ul>
 *
 * <p><b>白名单而非黑名单</b>：只有明确知道「再试一次可能就好了」的才包成可重试类型，将来新增的错误码
 * 默认不重试。理由见 {@link WorkflowNodeRetryableException} 类注释。</p>
 *
 * <p>只认 {@link LlmException}：知识库检索里的向量 SQL 失败等非 LLM 故障不在此列——不猜、不重试。</p>
 */
final class LlmRetryClassifier {

    /** 节点失败统一用 5007（与各 handler 自身抛配置错误时同一个码）；具体原因在 message 里 */
    private static final WorkflowErrorCode NODE_FAILED = WorkflowErrorCode.GRAPH_NOT_RUNNABLE;

    private LlmRetryClassifier() {
    }

    /**
     * 可重试就包成 {@link WorkflowNodeRetryableException}，否则<b>原样返回</b>（含非 LLM 异常）。
     * 调用方直接 {@code throw} 返回值即可。
     */
    static RuntimeException wrap(RuntimeException e) {
        if (!(e instanceof LlmException llmException) || !isRetryable(llmException)) {
            return e;
        }
        return new WorkflowNodeRetryableException(NODE_FAILED,
                "模型调用失败（可重试）: " + llmException.getMessage(), llmException);
    }

    private static boolean isRetryable(LlmException e) {
        if (e.getErrorCode() == LlmErrorCode.CONNECTION_ERROR.getCode()) {
            return true;
        }
        if (e.getErrorCode() != LlmErrorCode.HTTP_ERROR.getCode()) {
            return false;
        }
        int status = e.getHttpStatus();
        return status == 429 || status >= 500;
    }
}
