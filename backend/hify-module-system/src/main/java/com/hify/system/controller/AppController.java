package com.hify.system.controller;

import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import com.hify.framework.log.Log;
import com.hify.system.dto.request.AppCreateRequest;
import com.hify.system.dto.request.AppQuery;
import com.hify.system.dto.request.AppStatusCommand;
import com.hify.system.dto.request.AppUpdateRequest;
import com.hify.system.dto.response.AppDetailVO;
import com.hify.system.dto.response.AppVO;
import com.hify.system.service.AppService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 应用管理接口：/api/v1/system/apps（登录态可访问，鉴权由 sa-token 拦截器统一保证）。
 */
@RestController
@RequestMapping("/api/v1/system/apps")
@RequiredArgsConstructor
public class AppController {

    private final AppService appService;

    @GetMapping
    public Result<PageResult<AppVO>> page(AppQuery query) {
        return Result.ok(appService.pageApps(query));
    }

    /** 详情（含 promptTemplate，编辑回显用） */
    @GetMapping("/{id}")
    public Result<AppDetailVO> detail(@PathVariable Long id) {
        return Result.ok(appService.detail(id));
    }

    @PostMapping
    @Log("app.create")
    public Result<AppVO> create(@Valid @RequestBody AppCreateRequest request) {
        return Result.ok(appService.create(request));
    }

    @PutMapping("/{id}")
    @Log("app.update")
    public Result<AppVO> update(@PathVariable Long id, @Valid @RequestBody AppUpdateRequest request) {
        return Result.ok(appService.update(id, request));
    }

    @PutMapping("/{id}/status")
    @Log("app.status")
    public Result<AppVO> changeStatus(@PathVariable Long id, @Valid @RequestBody AppStatusCommand command) {
        return Result.ok(appService.changeStatus(id, command));
    }

    @DeleteMapping("/{id}")
    @Log("app.delete")
    public Result<Void> delete(@PathVariable Long id) {
        appService.delete(id);
        return Result.ok();
    }
}
