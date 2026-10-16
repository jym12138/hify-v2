package com.hify.system.controller;

import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import com.hify.framework.log.Log;
import com.hify.system.dto.request.ApiKeyCreateRequest;
import com.hify.system.dto.request.ApiKeyQuery;
import com.hify.system.dto.request.ApiKeyStatusCommand;
import com.hify.system.dto.request.ApiKeyUpdateRequest;
import com.hify.system.dto.response.ApiKeyCreateVO;
import com.hify.system.dto.response.ApiKeyVO;
import com.hify.system.service.ApiKeyService;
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
 * API Key 管理接口：/api/v1/system/api-keys（登录态可访问，鉴权由 sa-token 拦截器统一保证）。
 */
@RestController
@RequestMapping("/api/v1/system/api-keys")
@RequiredArgsConstructor
public class ApiKeyController {

    private final ApiKeyService apiKeyService;

    @GetMapping
    public Result<PageResult<ApiKeyVO>> page(ApiKeyQuery query) {
        return Result.ok(apiKeyService.pageApiKeys(query));
    }

    /** 创建：明文仅此响应一次，须立即保存 */
    @PostMapping
    @Log("apiKey.create")
    public Result<ApiKeyCreateVO> create(@Valid @RequestBody ApiKeyCreateRequest request) {
        return Result.ok(apiKeyService.create(request));
    }

    @PutMapping("/{id}")
    @Log("apiKey.update")
    public Result<ApiKeyVO> update(@PathVariable Long id, @Valid @RequestBody ApiKeyUpdateRequest request) {
        return Result.ok(apiKeyService.update(id, request));
    }

    @PutMapping("/{id}/status")
    @Log("apiKey.status")
    public Result<ApiKeyVO> changeStatus(@PathVariable Long id, @Valid @RequestBody ApiKeyStatusCommand command) {
        return Result.ok(apiKeyService.changeStatus(id, command));
    }

    @DeleteMapping("/{id}")
    @Log("apiKey.delete")
    public Result<Void> delete(@PathVariable Long id) {
        apiKeyService.delete(id);
        return Result.ok();
    }
}
