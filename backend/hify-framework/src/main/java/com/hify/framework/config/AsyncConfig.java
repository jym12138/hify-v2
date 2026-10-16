package com.hify.framework.config;

import com.hify.framework.log.MdcTaskDecorator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 异步线程池配置（见 code-organization §9.4：禁止 new Thread / Executors 建池，一律显式线程池）。
 *
 * <ul>
 *   <li>{@code asyncExecutor}（默认，@Primary）：通用 {@code @Async}（文档解析、工作流执行等），
 *       队列满走 CallerRunsPolicy 兜底不丢任务。</li>
 *   <li>{@code llmExecutor}：仅跑「外部 LLM 读取 + SseEmitter.send」（见 tech-solutions 1.6），
 *       队列满走 AbortPolicy 快速失败，由调用方捕获后 completeWithError，避免阻塞 Tomcat 线程。</li>
 * </ul>
 *
 * <p>两个池都装配 {@link MdcTaskDecorator} 传播 trace_id。</p>
 *
 * <p>{@code @EnableScheduling} 供工作流 SSE 的定时任务使用（心跳 ping、终态 channel 过期清理）。</p>
 */
@Configuration
@EnableAsync
@EnableScheduling
public class AsyncConfig {

    /**
     * 通用异步任务线程池（@Async 默认使用）
     */
    @Primary
    @Bean(name = "asyncExecutor")
    public ThreadPoolTaskExecutor asyncExecutor() {
        return build("async-", 4, 8, 200, new ThreadPoolExecutor.CallerRunsPolicy());
    }

    /**
     * LLM 流式专用线程池（不占 Tomcat 线程）
     */
    @Bean(name = "llmExecutor")
    public ThreadPoolTaskExecutor llmExecutor() {
        return build("llm-", 10, 20, 1000, new ThreadPoolExecutor.AbortPolicy());
    }

    private ThreadPoolTaskExecutor build(String prefix, int core, int max, int queueCapacity,
                                         RejectedExecutionHandler handler) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix(prefix);
        executor.setCorePoolSize(core);
        executor.setMaxPoolSize(max);
        executor.setQueueCapacity(queueCapacity);
        executor.setRejectedExecutionHandler(handler);
        executor.setTaskDecorator(new MdcTaskDecorator());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
