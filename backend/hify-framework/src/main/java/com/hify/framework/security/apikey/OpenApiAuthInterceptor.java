package com.hify.framework.security.apikey;

import com.hify.common.constant.CacheKey;
import com.hify.common.enums.ErrorCode;
import com.hify.framework.util.RedisRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Optional;

/**
 * 开放接口（/v1/open/**）鉴权拦截器：Bearer API Key 认证 + 按 Key 限流 + 身份上下文注入。
 *
 * <p>链路：WebMvcConfig 已把 /v1/open/** 从 sa-token 登录拦截中排除，改由本拦截器把关；
 * 认证委托给容器中的 {@link ApiKeyAuthenticator} 实现（system 模块，framework 零业务依赖，
 * 无实现则全部拒绝）。认证成功后身份写入 {@link OpenApiContext}，afterCompletion 清理，
 * 防线程池线程复用串身份。</p>
 */
@Slf4j
@Component
public class OpenApiAuthInterceptor implements HandlerInterceptor {

    /** 单 Key 限流：120 次 / 60 秒（固定窗口） */
    private static final int RATE_LIMIT = 120;
    private static final long RATE_WINDOW_SECONDS = 60;

    private final Optional<ApiKeyAuthenticator> authenticator;
    private final RedisRateLimiter rateLimiter;

    public OpenApiAuthInterceptor(Optional<ApiKeyAuthenticator> authenticator, RedisRateLimiter rateLimiter) {
        this.authenticator = authenticator;
        this.rateLimiter = rateLimiter;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String key = resolveBearerKey(request);
        if (key == null) {
            throw ApiKeyAuthException.invalid();
        }
        ApiKeyAuthenticator auth = authenticator
                .orElseThrow(() -> new ApiKeyAuthException(ErrorCode.OPEN_API_UNAUTHORIZED, "开放接口未启用"));
        OpenApiPrincipal principal = auth.authenticate(key);

        String rateKey = CacheKey.RATE_LIMIT + CacheKey.SEPARATOR + "open" + CacheKey.SEPARATOR + principal.getKeyId();
        if (!rateLimiter.tryAcquire(rateKey, RATE_LIMIT, RATE_WINDOW_SECONDS)) {
            log.warn("开放接口限流: keyId={}", principal.getKeyId());
            throw ApiKeyAuthException.rateLimited();
        }

        OpenApiContext.set(principal);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        OpenApiContext.clear();
    }

    /**
     * 解析 Authorization: Bearer &lt;key&gt;；缺失/格式错误返回 null（统一按无效处理，防探测）。
     */
    private String resolveBearerKey(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        String key = header.substring(7).trim();
        return key.isEmpty() ? null : key;
    }
}
