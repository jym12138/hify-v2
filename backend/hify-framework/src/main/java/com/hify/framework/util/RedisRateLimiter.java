package com.hify.framework.util;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;

/**
 * 基于 Redis 的固定窗口限流器（Lua 原子计数 + 首次置过期）。
 *
 * <p>用于接口防刷（尤其 LLM 调用控频控成本）。key 建议走 {@code com.hify.common.constant.CacheKey#RATE_LIMIT}
 * 前缀 + 业务 + 主体（如 {@code hify:ratelimit:chat:{userId}}）。</p>
 */
@Component
public class RedisRateLimiter {

    private static final DefaultRedisScript<Long> FIXED_WINDOW_SCRIPT = new DefaultRedisScript<>(
            "local current = redis.call('incr', KEYS[1])\n" +
                    "if current == 1 then\n" +
                    "  redis.call('expire', KEYS[1], ARGV[1])\n" +
                    "end\n" +
                    "return current",
            Long.class
    );

    private final StringRedisTemplate stringRedisTemplate;

    public RedisRateLimiter(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    /**
     * 尝试获取一次配额（固定窗口）。
     *
     * @param key           限流 key
     * @param limit         窗口内最大次数
     * @param windowSeconds 窗口秒数
     * @return true 未超限；false 已触发限流
     */
    public boolean tryAcquire(String key, int limit, long windowSeconds) {
        Long current = stringRedisTemplate.execute(FIXED_WINDOW_SCRIPT,
                Collections.singletonList(key), String.valueOf(windowSeconds));
        return current != null && current <= limit;
    }
}
