package com.hify.llm.controller;

import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import com.hify.framework.log.Log;
import com.hify.llm.dto.request.ProviderCreateRequest;
import com.hify.llm.dto.request.ProviderQuery;
import com.hify.llm.dto.request.ProviderUpdateRequest;
import com.hify.llm.dto.response.ConnectionTestVO;
import com.hify.llm.dto.response.ProviderVO;
import com.hify.llm.service.ProviderService;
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
 * 模型提供商管理接口：/api/v1/llm/providers。
 */
@RestController
@RequestMapping("/api/v1/llm/providers")
@RequiredArgsConstructor
public class ProviderController {

    private final ProviderService providerService;

    @GetMapping
    public Result<PageResult<ProviderVO>> page(ProviderQuery query) {
        return Result.ok(providerService.pageProviders(query));
    }

    @PostMapping
    @Log("llm.provider.create")
    public Result<ProviderVO> create(@Valid @RequestBody ProviderCreateRequest request) {
        return Result.ok(providerService.create(request));
    }

    @PutMapping("/{id}")
    @Log("llm.provider.update")
    public Result<ProviderVO> update(@PathVariable Long id, @Valid @RequestBody ProviderUpdateRequest request) {
        return Result.ok(providerService.update(id, request));
    }

    @DeleteMapping("/{id}")
    @Log("llm.provider.delete")
    public Result<Void> delete(@PathVariable Long id) {
        providerService.delete(id);
        return Result.ok();
    }

    /** 连通性测试：优先实打实调用名下模型（EMBEDDING 优先，其次 CHAT），无模型时退回 GET /models */
    @PostMapping("/{id}/test-connection")
    public Result<ConnectionTestVO> testConnection(@PathVariable Long id) {
        return Result.ok(providerService.testConnection(id));
    }
}
