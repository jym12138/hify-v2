package com.hify.workflow.exception;

import com.hify.workflow.enums.WorkflowErrorCode;

/**
 * <b>可重试</b>的节点失败：传输类故障，换个时机重试有可能成功。
 *
 * <p>引擎<b>只重试这一个类型</b>（见 {@code ExecutionRun#executeWithRetry}）。这么设计是因为
 * {@link WorkflowException} 同时覆盖两类语义完全相反的失败：</p>
 * <ul>
 *   <li><b>确定性</b>——「未选择模型」「未填写请求地址」「模型 id 非法」「SpEL 求值失败」。
 *       同样的输入重试一万次也是同样的错，重试纯属浪费（还会把一次快速的报错拖成十几秒）。</li>
 *   <li><b>瞬时性</b>——连接超时、被拒、限流。这类才是重试的价值所在。</li>
 * </ul>
 *
 * <p>两者都在 {@code WorkflowException} 里，按类型分不开，所以不能反过来做「默认重试 + 黑名单」：
 * 黑名单会把 HTTP 节点的传输失败也一起挡掉（{@code HttpNodeHandler#send} 历史上就是把连接失败
 * 包成 {@code GRAPH_NOT_RUNNABLE} 的）。改为<b>白名单</b>——只有明确知道「再试一次可能就好了」的
 * 地方才抛本异常。</p>
 *
 * <p>副产物：{@code code} / {@code branch} 这类纯确定性节点天然不会抛本异常，于是自动不重试，
 * 不需要额外维护「哪些节点类型可重试」的白名单。</p>
 */
public class WorkflowNodeRetryableException extends WorkflowException {

    public WorkflowNodeRetryableException(WorkflowErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public WorkflowNodeRetryableException(WorkflowErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }

    /**
     * 重试次数用尽后转包同一个异常，只把「已重试 N 次」补进 message。
     *
     * <p>沿用一个已有异常携带的数字错误码：{@code BizException} 只存 Integer，转包时拿不到枚举，
     * 没必要为此再查一次表。</p>
     */
    public WorkflowNodeRetryableException(Integer errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }
}
