package com.hify.workflow.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 运行中的 {@link ExecutionRun} 注册表：给「取消运行」提供找到那次运行的入口。
 *
 * <p>为什么需要它：{@code ExecutionRun} 原本是 {@code new ExecutionRun(...).run()} 一次性对象，
 * 构造完就丢，谁都拿不到句柄——{@link WorkflowSseRegistry} 只存 emitter 通道，够不到调度器。
 * 取消要能喊停一个正在跑的协调器循环，就必须先能按 instanceId 找到它。</p>
 *
 * <p><b>不持有终态实例</b>：run 跑完即注销，所以「注册表里没有」只代表「没有在跑的 run」，
 * 不代表实例不存在。取消接口据此区分「喊停」与「兜底直接置终态」。</p>
 */
@Slf4j
@Component
public class WorkflowRunRegistry {

    private final ConcurrentHashMap<Long, ExecutionRun> runs = new ConcurrentHashMap<>();

    /** 运行开始前注册（在 {@code run()} 之前，否则取消可能赶在注册前到达而丢失） */
    public void register(Long instanceId, ExecutionRun run) {
        runs.put(instanceId, run);
    }

    /** 运行结束（含异常路径）注销；只在还是自己那次运行时才移除，避免误删后来的同 id 运行 */
    public void unregister(Long instanceId, ExecutionRun run) {
        runs.remove(instanceId, run);
    }

    /**
     * 请求取消。
     *
     * @return true 表示找到了正在跑的 run 并已喊停；false 表示当前进程里没有它在跑
     *         （可能已跑完，也可能是重启前的遗留——调用方需要自己兜底）
     */
    public boolean requestCancel(Long instanceId) {
        ExecutionRun run = runs.get(instanceId);
        if (run == null) {
            return false;
        }
        run.requestCancel();
        log.info("已请求取消工作流运行: instanceId={}", instanceId);
        return true;
    }
}
