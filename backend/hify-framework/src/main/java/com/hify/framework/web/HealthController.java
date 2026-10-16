package com.hify.framework.web;

import com.hify.common.result.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 健康检查接口：GET /api/v1/health，供负载均衡探活 / 前端判断服务可用。
 *
 * <p>返回统一 {@link Result} 包络；与 Actuator 的 /actuator/health（指标型）互补，
 * 本接口更偏「进程存活 + 对外统一响应格式」。</p>
 */
@RestController
@RequestMapping("/api/v1")
public class HealthController {

    @GetMapping("/health")
    public Result<String> check() {
        return Result.ok("Hify is running");
    }
}
