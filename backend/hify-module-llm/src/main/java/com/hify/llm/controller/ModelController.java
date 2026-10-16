package com.hify.llm.controller;

import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import com.hify.framework.log.Log;
import com.hify.llm.dto.request.ModelCreateRequest;
import com.hify.llm.dto.request.ModelQuery;
import com.hify.llm.dto.request.ModelUpdateRequest;
import com.hify.llm.dto.response.ModelVO;
import com.hify.llm.service.ModelService;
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
 * 模型管理接口：/api/v1/llm/models。
 */
@RestController
@RequestMapping("/api/v1/llm/models")
@RequiredArgsConstructor
public class ModelController {

    private final ModelService modelService;

    @GetMapping
    public Result<PageResult<ModelVO>> page(ModelQuery query) {
        return Result.ok(modelService.pageModels(query));
    }

    @PostMapping
    @Log("llm.model.create")
    public Result<ModelVO> create(@Valid @RequestBody ModelCreateRequest request) {
        return Result.ok(modelService.create(request));
    }

    @PutMapping("/{id}")
    @Log("llm.model.update")
    public Result<ModelVO> update(@PathVariable Long id, @Valid @RequestBody ModelUpdateRequest request) {
        return Result.ok(modelService.update(id, request));
    }

    @DeleteMapping("/{id}")
    @Log("llm.model.delete")
    public Result<Void> delete(@PathVariable Long id) {
        modelService.delete(id);
        return Result.ok();
    }
}
