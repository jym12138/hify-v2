package com.hify.framework.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.router.SaRouter;
import cn.dev33.satoken.stp.StpUtil;
import com.hify.framework.security.apikey.OpenApiAuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * WebMvc 装配：跨域（CORS）+ sa-token 登录鉴权拦截器 + 开放接口 API Key 鉴权拦截器。
 *
 * <p>鉴权：除白名单外所有请求要求已登录（{@code StpUtil.checkLogin()}）；
 * 未登录抛 {@code NotLoginException}，由 {@code GlobalExceptionHandler} 统一转 1002。
 * 开放接口 /v1/open/** 不走登录态，改由 {@link OpenApiAuthInterceptor} 做 Bearer API Key 认证。</p>
 *
 * <p>CORS 预检请求由 Spring 的 CorsInterceptor 在拦截器链最前短路处理，不会走到本鉴权拦截器。</p>
 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    /** 免登录白名单（登录接口、健康检查、开放接口、监控、错误页） */
    private static final String[] EXCLUDE_PATHS = {
            "/api/v1/health",
            "/api/v1/auth/login",   // 登录接口（system 模块实现后放行）
            "/v1/open/**",          // 开放接口：由 OpenApiAuthInterceptor 鉴权，不在此要求登录态
            "/actuator/**",
            "/error"
    };

    private final OpenApiAuthInterceptor openApiAuthInterceptor;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true)
                .maxAge(3600);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 开放接口先走 API Key 鉴权（preHandle 抛异常即短路，不会进入后续业务）
        // 一律经 AsyncDispatchBypassInterceptor 包装：SSE 完成时的 ASYNC dispatch 不重复鉴权
        registry.addInterceptor(new AsyncDispatchBypassInterceptor(openApiAuthInterceptor))
                .addPathPatterns("/v1/open/**");
        registry.addInterceptor(new AsyncDispatchBypassInterceptor(new SaInterceptor(handler ->
                        SaRouter.match("/**")
                                .notMatch(EXCLUDE_PATHS)
                                .check(r -> StpUtil.checkLogin()))))
                .addPathPatterns("/**");
    }
}
