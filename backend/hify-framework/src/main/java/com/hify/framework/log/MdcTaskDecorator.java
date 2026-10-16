package com.hify.framework.log;

import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

import java.util.Map;

/**
 * 线程池 MDC 传播装饰器：把提交线程的 MDC（含 trace_id）复制到执行线程，任务结束后还原。
 *
 * <p>装配到 {@code ThreadPoolTaskExecutor} 的 {@code setTaskDecorator} 上，
 * 保证 {@code @Async} / LLM 流式线程的日志与主请求同一条 trace_id。</p>
 */
public class MdcTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable runnable) {
        Map<String, String> context = MDC.getCopyOfContextMap();
        return () -> {
            Map<String, String> previous = MDC.getCopyOfContextMap();
            if (context != null) {
                MDC.setContextMap(context);
            } else {
                MDC.clear();
            }
            try {
                runnable.run();
            } finally {
                if (previous != null) {
                    MDC.setContextMap(previous);
                } else {
                    MDC.clear();
                }
            }
        };
    }
}
