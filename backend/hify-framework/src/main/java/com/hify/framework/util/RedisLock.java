package com.hify.framework.util;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collections;
import java.util.UUID;

/**
 * 基于 Redis 的简单分布式锁（SET NX EX + Lua 原子释放）。
 *
 * <p>用法：</p>
 * <pre>{@code
 * String token = redisLock.acquire("hify:lock:doc:123", 30);
 * if (token == null) { throw new BizException(...); }
 * try { ... } finally { redisLock.release("hify:lock:doc:123", token); }
 * }</pre>
 *
 * <p>释放时校验 token 一致才删除，避免误删他人锁（本机 10-20 人单实例，锁用于防并发重复任务）。</p>
 */
@Component
public class RedisLock {

    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then " +
                    "return redis.call('del', KEYS[1]) " +
                    "else return 0 end",
            Long.class
    );

    private final StringRedisTemplate stringRedisTemplate;

    public RedisLock(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    /**
     * 尝试加锁。
     *
     * @param key           锁 key
     * @param expireSeconds 锁自动过期秒数（防死锁，需大于业务执行时长）
     * @return 加锁成功返回 token（释放时回传）；失败返回 null
     */
    public String acquire(String key, long expireSeconds) {
        String token = UUID.randomUUID().toString();
        Boolean ok = stringRedisTemplate.opsForValue().setIfAbsent(key, token, Duration.ofSeconds(expireSeconds));
        return Boolean.TRUE.equals(ok) ? token : null;
    }

    /**
     * 释放锁（仅持有者 token 匹配才删除）。
     *
     * @return true 释放成功；false 锁不存在或已被他人持有
     */
    public boolean release(String key, String token) {
        if (token == null) {
            return false;
        }
        Long result = stringRedisTemplate.execute(RELEASE_SCRIPT, Collections.singletonList(key), token);
        return result != null && result == 1L;
    }
}
