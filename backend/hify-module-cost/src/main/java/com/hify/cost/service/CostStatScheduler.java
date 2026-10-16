package com.hify.cost.service;

import com.hify.framework.util.RedisLock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 成本预聚合的调度入口。
 *
 * <p><b>为什么不把 {@code @Scheduled} 写在 {@link CostStatAggregator} 上</b>：同一个 bean 内部
 * {@code this.aggregateRecent()} 是直接调用，绕过 Spring 代理，{@code @Transactional} 会静默失效
 * ——不报错、不回滚、只留下半截数据。所以调度必须待在一个只负责「加锁 + 调用」的独立 bean 里。</p>
 *
 * <p>为什么是 10 分钟而不是每天凌晨一次：{@code cost_usage_stat} 按<b>天</b>聚合，只跑日批的话
 * 用户点开「今天」会看到空白。重算窗口只有几天、表本身很小，这个频率的代价可以忽略。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CostStatScheduler {

    /** 锁 key；RedisLock 全仓就为这类「防并发重复任务」准备的 */
    static final String LOCK_KEY = "hify:lock:cost:stat:aggregate";

    /** 锁自动过期秒数，需大于一次重算的耗时（含首次全量回填） */
    static final long LOCK_EXPIRE_SECONDS = 900L;

    private final CostStatAggregator costStatAggregator;
    private final RedisLock redisLock;

    /**
     * 每 {@code hify.cost.stat.interval-ms}（默认 10 分钟）重算一次短窗口。
     *
     * <p>用 {@code fixedDelay} 而非 {@code fixedRate}：上一轮跑完才计时，跑批变慢不会堆积。</p>
     *
     * <p>异常在此吞掉但记日志：{@code @Scheduled} 任务抛异常不会中断后续调度，但把堆栈丢给
     * Spring 默认处理器不如自己记一条带上下文的 error。</p>
     */
    @Scheduled(fixedDelayString = "${hify.cost.stat.interval-ms:600000}")
    public void aggregateRecent() {
        String token = redisLock.acquire(LOCK_KEY, LOCK_EXPIRE_SECONDS);
        if (token == null) {
            log.debug("成本预聚合已有实例在跑，本轮跳过");
            return;
        }
        try {
            costStatAggregator.aggregateRecent();
        } catch (Exception e) {
            log.error("成本预聚合失败，本轮结果已回滚，下轮会重试", e);
        } finally {
            redisLock.release(LOCK_KEY, token);
        }
    }
}
