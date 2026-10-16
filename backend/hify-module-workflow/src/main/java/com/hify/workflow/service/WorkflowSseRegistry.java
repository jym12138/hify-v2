package com.hify.workflow.service;

import com.hify.framework.sse.SseEmitterHelper;
import com.hify.framework.sse.SseEvent;
import com.hify.workflow.dto.response.WorkflowInstanceEventVO;
import com.hify.workflow.dto.response.WorkflowSnapshotVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 工作流运行事件广播：instanceId → {@link InstanceChannel}，负责订阅、广播、终态与心跳。
 *
 * <h3>事件协议</h3>
 * <table>
 *   <tr><th>event</th><th>data</th><th>时机</th></tr>
 *   <tr><td>{@code snapshot}</td><td>{@link WorkflowSnapshotVO}</td><td>订阅成功时（一次）</td></tr>
 *   <tr><td>{@code node_started}</td><td>{@link com.hify.workflow.dto.response.WorkflowNodeEventVO}</td><td>节点开始</td></tr>
 *   <tr><td>{@code node_finished}</td><td>{@link com.hify.workflow.dto.response.WorkflowNodeEventVO}</td><td>节点结束（含 SKIPPED）</td></tr>
 *   <tr><td>{@code instance_finished}</td><td>{@link WorkflowInstanceEventVO}</td><td>运行结束</td></tr>
 *   <tr><td>{@code ping}</td><td>{@code {timestamp}}</td><td>每 15s，防代理掐空闲连接</td></tr>
 * </table>
 *
 * <h3>订阅竞态</h3>
 * 节点是「<b>先写库、再广播</b>」，所以订阅晚于某个节点完成时只会「错过事件」，而不会「看到错误状态」——
 * 错过的那部分由 {@code snapshot} 补齐。因此订阅顺序是：<b>先在锁内注册、再推快照</b>，
 * 保证最坏情况是重复事件（前端幂等），而不是丢事件。
 *
 * <h3>通道生命周期</h3>
 * 终态后通道保留 {@link #CHANNEL_TTL_MILLIS}，供「跑完才点进来」的订阅者回放；
 * 到期由定时任务清除。运行中的通道不清理。
 */
@Slf4j
@Component
public class WorkflowSseRegistry {

    public static final String EVENT_SNAPSHOT = "snapshot";
    public static final String EVENT_NODE_STARTED = "node_started";
    public static final String EVENT_NODE_FINISHED = "node_finished";
    public static final String EVENT_INSTANCE_FINISHED = "instance_finished";
    public static final String EVENT_PING = "ping";

    /** 终态通道保留时长 */
    private static final long CHANNEL_TTL_MILLIS = TimeUnit.MINUTES.toMillis(10);

    /** 心跳间隔（毫秒） */
    private static final long PING_INTERVAL_MILLIS = 15_000L;

    private static final String STATUS_RUNNING = "RUNNING";

    private final Map<Long, InstanceChannel> channels = new ConcurrentHashMap<>();

    /**
     * 订阅某次运行的事件流。
     *
     * @param snapshot 调用方（在锁外、事务外）查库构建好的当前快照
     * @return 已按当前状态处理过的 emitter：运行中则注册等待增量事件，已结束则回放快照后立即收尾
     */
    public SseEmitter subscribe(Long instanceId, WorkflowSnapshotVO snapshot) {
        SseEmitter emitter = SseEmitterHelper.createEmitter();
        InstanceChannel channel = channels.computeIfAbsent(instanceId, id -> new InstanceChannel());

        synchronized (channel.lock()) {
            // 双保险：快照是锁外查的，这一瞬间运行可能刚好结束，所以锁内再看一眼通道终态
            if (channel.isFinished() || isFinished(snapshot.status())) {
                SseEmitterHelper.send(emitter, SseEvent.of(EVENT_SNAPSHOT, snapshot));
                SseEmitterHelper.send(emitter, SseEvent.of(EVENT_INSTANCE_FINISHED, instanceEventOf(snapshot)));
                SseEmitterHelper.complete(emitter);
                return emitter;
            }
            channel.register(emitter);
            SseEmitterHelper.send(emitter, SseEvent.of(EVENT_SNAPSHOT, snapshot));
        }
        return emitter;
    }

    /**
     * 广播增量事件。
     *
     * <p>没人订阅时不建通道：事件本身已落 {@code wf_node_exec}，晚订阅者靠快照补齐，无需为它留内存。</p>
     */
    public void broadcast(Long instanceId, SseEvent event) {
        InstanceChannel channel = channels.get(instanceId);
        if (channel == null) {
            return;
        }
        channel.broadcast(event);
    }

    /** 运行结束：推终态事件并收尾所有订阅者（通道留着供回放） */
    public void finish(Long instanceId, WorkflowInstanceEventVO terminal) {
        InstanceChannel channel = channels.get(instanceId);
        if (channel == null) {
            return;
        }
        channel.finish(SseEvent.of(EVENT_INSTANCE_FINISHED, terminal));
    }

    /** 心跳：防反向代理把长时间无数据的连接掐掉 */
    @Scheduled(fixedDelay = PING_INTERVAL_MILLIS)
    public void pingSubscribers() {
        if (channels.isEmpty()) {
            return;
        }
        SseEvent ping = SseEvent.of(EVENT_PING, Map.of("timestamp", System.currentTimeMillis()));
        channels.forEach((instanceId, channel) -> {
            if (!channel.isFinished()) {
                channel.broadcast(ping);
            }
        });
    }

    /** 清理过期终态通道（运行中的通道不动） */
    @Scheduled(fixedDelay = 60_000L)
    public void evictExpiredChannels() {
        long now = System.currentTimeMillis();
        boolean removed = channels.entrySet().removeIf(entry -> {
            InstanceChannel channel = entry.getValue();
            return channel.isFinished() && now - channel.finishedAt() > CHANNEL_TTL_MILLIS;
        });
        if (removed) {
            log.debug("清理过期工作流事件通道，剩余 {}", channels.size());
        }
    }

    private boolean isFinished(String status) {
        return status != null && !STATUS_RUNNING.equals(status);
    }

    private WorkflowInstanceEventVO instanceEventOf(WorkflowSnapshotVO snapshot) {
        return new WorkflowInstanceEventVO(snapshot.instanceId(), snapshot.status(), snapshot.output(),
                snapshot.errorMsg(), snapshot.endTime());
    }
}
