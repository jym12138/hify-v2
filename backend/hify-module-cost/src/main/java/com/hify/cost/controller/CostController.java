package com.hify.cost.controller;

import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import com.hify.cost.dto.request.CostCallLogQuery;
import com.hify.cost.dto.request.CostDashboardQuery;
import com.hify.cost.dto.response.CostCallLogVO;
import com.hify.cost.dto.response.CostDashboardVO;
import com.hify.cost.service.CostService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 成本/用量接口：/api/v1/cost。
 *
 * <p>鉴权走全局 {@code SaInterceptor}（WebMvcConfig），不加注解——全仓无 {@code @SaCheckLogin}。
 * 所有登录用户可见全部成本数据，与项目「权限从简」一致。</p>
 */
@RestController
@RequestMapping("/api/v1/cost")
@RequiredArgsConstructor
public class CostController {

    private final CostService costService;

    /** 看板：总览 + 每日趋势 + 按应用/模型排行 */
    @GetMapping("/dashboard")
    public Result<CostDashboardVO> dashboard(CostDashboardQuery query) {
        return Result.ok(costService.getDashboard(query));
    }

    /** LLM 调用明细（分页，时间范围必填） */
    @GetMapping("/call-logs")
    public Result<PageResult<CostCallLogVO>> callLogs(CostCallLogQuery query) {
        return Result.ok(costService.pageCallLogs(query));
    }
}
