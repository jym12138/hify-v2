package com.hify.workflow.service;

/**
 * 节点重试策略（引擎内部值对象，不落库）。
 *
 * <p>默认值来自 {@code hify.workflow.retry.*}，可被节点配置 {@code properties.config.retry} 覆盖。
 * 只有抛 {@link com.hify.workflow.exception.WorkflowNodeRetryableException} 的失败才会走重试，
 * 本对象只描述「重试几次、隔多久」，不决定「什么错该重试」。</p>
 *
 * @param maxAttempts 总尝试次数（含首次）。1 = 不重试
 * @param backoffMs   首次重试前的等待毫秒；后续按 2 倍递增
 * @param maxBackoffMs 单次等待上限，防止指数增长把池线程占死
 */
public record NodeRetryPolicy(int maxAttempts, long backoffMs, long maxBackoffMs) {

    /** 节点配置里承载重试参数的键：{@code properties.config.retry = {maxAttempts, backoffMs}} */
    public static final String CONFIG_KEY = "retry";

    public static final NodeRetryPolicy DEFAULT = new NodeRetryPolicy(3, 500L, 4_000L);

    public NodeRetryPolicy {
        // 配置写错不该让运行挂掉，收敛到合法区间即可
        if (maxAttempts < 1) {
            maxAttempts = 1;
        }
        if (backoffMs < 0) {
            backoffMs = 0;
        }
        if (maxBackoffMs < backoffMs) {
            maxBackoffMs = backoffMs;
        }
    }

    /** 第 {@code attempt} 次尝试失败后（attempt 从 1 起）要等多久再试下一次 */
    public long backoffForAttempt(int attempt) {
        long delay = backoffMs;
        for (int i = 1; i < attempt; i++) {
            delay = Math.min(delay * 2, maxBackoffMs);
        }
        return Math.min(delay, maxBackoffMs);
    }

    /**
     * 用节点配置里的 {@code retry} 覆盖默认值。
     *
     * <p>读<b>原始</b> config：{@code retry} 里都是数字，内插没有意义，但内插会把它当普通值处理，
     * 万一将来有人在里面写字符串反而会得到意外结果。这里显式只认数字。</p>
     */
    public static NodeRetryPolicy fromNodeConfig(Object rawRetry) {
        if (!(rawRetry instanceof java.util.Map<?, ?> map)) {
            return DEFAULT;
        }
        Integer maxAttempts = asInt(map.get("maxAttempts"));
        Long backoff = asLong(map.get("backoffMs"));
        return new NodeRetryPolicy(
                maxAttempts == null ? DEFAULT.maxAttempts() : maxAttempts,
                backoff == null ? DEFAULT.backoffMs() : backoff,
                DEFAULT.maxBackoffMs());
    }

    private static Integer asInt(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    private static Long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }
}
