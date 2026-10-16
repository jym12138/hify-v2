package com.hify.framework.config;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 包装 {@link HandlerInterceptor}，仅在实际请求（REQUEST 调度）时执行委托逻辑。
 *
 * <p>SSE 等异步请求完成时，容器会发起 ASYNC dispatch 二次进入 DispatcherServlet，
 * 拦截器链会再跑一遍。此时 sa-token 请求上下文已随首次调度回收（ThreadLocal 未初始化），
 * 重复鉴权会抛 {@code SaTokenContextException}，导致 async dispatch 失败、
 * 响应无法正常终结（chunked 缺结束块、连接悬挂、前端「正在生成」卡死）。
 * ASYNC dispatch 属于同一请求的延续，鉴权已在首次 REQUEST 调度完成，此处直接放行。</p>
 *
 * <p>{@link #afterCompletion} 不委托：清理逻辑幂等，重复执行无害。</p>
 */
public class AsyncDispatchBypassInterceptor implements HandlerInterceptor {

    private final HandlerInterceptor delegate;

    public AsyncDispatchBypassInterceptor(HandlerInterceptor delegate) {
        this.delegate = delegate;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (request.getDispatcherType() != DispatcherType.REQUEST) {
            // ASYNC/ERROR 等二次调度：非首次进入，跳过鉴权
            return true;
        }
        return delegate.preHandle(request, response, handler);
    }
}
