package com.hify.framework.security.apikey;

/**
 * 开放接口调用方身份上下文：ThreadLocal 持有当前请求的 {@link OpenApiPrincipal}。
 *
 * <p>由 {@link OpenApiAuthInterceptor} 在 preHandle 写入、afterCompletion 清理；
 * 业务代码从 {@link #get()} 取调用方身份（keyId/keyName/appId），不读 HTTP 请求头。</p>
 */
public final class OpenApiContext {

    private static final ThreadLocal<OpenApiPrincipal> HOLDER = new ThreadLocal<>();

    private OpenApiContext() {
    }

    /** 写入当前请求身份（仅拦截器调用） */
    public static void set(OpenApiPrincipal principal) {
        HOLDER.set(principal);
    }

    /** 当前请求身份；非开放接口线程或未认证返回 null */
    public static OpenApiPrincipal get() {
        return HOLDER.get();
    }

    /** 当前请求身份；开放接口内必定存在，缺失视为异常（拦截器应已保证） */
    public static OpenApiPrincipal require() {
        OpenApiPrincipal principal = HOLDER.get();
        if (principal == null) {
            throw ApiKeyAuthException.invalid();
        }
        return principal;
    }

    /** 清理（仅拦截器在请求结束时调用，防线程池线程复用导致身份串用） */
    public static void clear() {
        HOLDER.remove();
    }
}
