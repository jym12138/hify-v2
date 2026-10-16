package com.hify.workflow.service;

import com.hify.framework.sse.SseEmitterHelper;
import com.hify.framework.sse.SseEvent;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 单次运行的 SSE 订阅通道。
 *
 * <p><b>所有发送都在同一把锁内串行化</b>：{@code SseEmitter.send} 不是线程安全的，而节点完成是并发的
 * （多个节点线程同时广播），不加锁会出现事件交错、帧损坏。</p>
 *
 * <p><b>发送失败 = 该订阅者断连，只把它摘掉，不影响本次运行</b>——这一点与对话流式相反：
 * 对话断连要取消上游 LLM 调用，而工作流是一次性执行，订阅者走了它也该跑完（结果反正落库）。</p>
 */
class InstanceChannel {

    private final Object lock = new Object();
    private final List<SseEmitter> subscribers = new ArrayList<>();

    private volatile boolean finished;
    private volatile SseEvent terminalEvent;
    private volatile long finishedAt;

    Object lock() {
        return lock;
    }

    boolean isFinished() {
        return finished;
    }

    SseEvent terminalEvent() {
        return terminalEvent;
    }

    /** 终态时刻（供定时任务清理过期通道） */
    long finishedAt() {
        return finishedAt;
    }

    /** 注册订阅者。调用方须持有 {@link #lock()}，保证「注册 → 推快照」之间不会插进广播 */
    void register(SseEmitter emitter) {
        subscribers.add(emitter);
    }

    /** 广播事件；发送失败的订阅者被摘除 */
    void broadcast(SseEvent event) {
        synchronized (lock) {
            sendLocked(event);
        }
    }

    /**
     * 标记终态：推终态事件 → 结束全部订阅者。
     *
     * <p>幂等，重复调用只生效一次（实例终态只会写一次，但崩溃恢复等路径可能重复触发）。</p>
     */
    void finish(SseEvent terminal) {
        synchronized (lock) {
            if (finished) {
                return;
            }
            finished = true;
            terminalEvent = terminal;
            finishedAt = System.currentTimeMillis();
            sendLocked(terminal);
            for (SseEmitter emitter : subscribers) {
                SseEmitterHelper.complete(emitter);
            }
            subscribers.clear();
        }
    }

    private void sendLocked(SseEvent event) {
        Iterator<SseEmitter> iterator = subscribers.iterator();
        while (iterator.hasNext()) {
            if (!SseEmitterHelper.send(iterator.next(), event)) {
                iterator.remove();
            }
        }
    }
}
