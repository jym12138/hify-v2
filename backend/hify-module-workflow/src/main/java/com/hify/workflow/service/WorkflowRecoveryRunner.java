package com.hify.workflow.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时的孤儿实例清理。
 *
 * <p>单机单应用，进程一停所有在跑的实例就没了下文。重启后它们仍是 {@code RUNNING}，
 * 前端会永远转圈，所以启动时统一判死：实例置 FAILED（"应用重启，运行中断"），
 * 其下 RUNNING 的节点执行记录置 CANCELLED。</p>
 *
 * <p><b>不做自动续跑</b>：续跑要求每个节点幂等（LLM/HTTP 节点天然不幂等），超出 MVP 范围。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowRecoveryRunner implements ApplicationRunner {

    private final WorkflowInstanceService instanceService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            instanceService.recoverOrphans();
        } catch (RuntimeException e) {
            // 清理失败不能拦住应用启动：孤儿实例只影响历史展示，不影响新运行
            log.error("清理孤儿工作流实例失败", e);
        }
    }
}
