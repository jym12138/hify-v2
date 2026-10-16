package com.hify.framework.log;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * 全链路 trace_id 过滤器：每次请求注入 MDC，日志贯穿 trace_id（见 code-organization §9.3.5）。
 *
 * <ul>
 *   <li>优先复用上游传入的 {@code X-Trace-Id} 请求头（网关/前端可透传），否则生成 UUID。</li>
 *   <li>trace_id 同时回写响应头 {@code X-Trace-Id}，便于前端/排查侧关联。</li>
 *   <li>业务日志不要自造 requestId，统一用本过滤器注入的 {@link #MDC_KEY}。</li>
 * </ul>
 *
 * <p>异步任务（{@code @Async} / LLM 流式）经 {@link MdcTaskDecorator} 传播 MDC，保证子线程日志带同一 trace_id。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    /** 请求/响应头名 */
    public static final String TRACE_ID_HEADER = "X-Trace-Id";

    /** MDC key，与 logback-spring.xml 的 {@code %X{traceId:-}} 一致 */
    public static final String MDC_KEY = "traceId";

    /** 请求属性名：供业务代码按需取当前请求的 trace_id */
    public static final String ATTR_KEY = TraceIdFilter.class.getName() + ".traceId";

    /** trace_id 长度上限，防恶意超长头 */
    private static final int MAX_LENGTH = 64;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = resolveTraceId(request);
        MDC.put(MDC_KEY, traceId);
        request.setAttribute(ATTR_KEY, traceId);
        response.setHeader(TRACE_ID_HEADER, traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    private String resolveTraceId(HttpServletRequest request) {
        String header = request.getHeader(TRACE_ID_HEADER);
        if (header == null || header.isBlank()) {
            return UUID.randomUUID().toString().replace("-", "");
        }
        String traceId = header.trim();
        return traceId.length() > MAX_LENGTH ? traceId.substring(0, MAX_LENGTH) : traceId;
    }
}
