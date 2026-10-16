package com.hify.knowledge.controller;

import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import com.hify.framework.log.Log;
import com.hify.knowledge.dto.request.KnowledgeBaseCreateRequest;
import com.hify.knowledge.dto.request.KnowledgeBaseQuery;
import com.hify.knowledge.dto.request.KnowledgeBaseUpdateRequest;
import com.hify.knowledge.dto.response.KnowledgeBaseVO;
import com.hify.knowledge.service.KnowledgeBaseService;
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
 * 知识库管理接口：/api/v1/knowledge/bases（登录态可访问，鉴权由 sa-token 拦截器统一保证）。
 */
@RestController
@RequestMapping("/api/v1/knowledge/bases")
@RequiredArgsConstructor
public class KnowledgeBaseController {

    private final KnowledgeBaseService knowledgeBaseService;

    @GetMapping
    public Result<PageResult<KnowledgeBaseVO>> page(KnowledgeBaseQuery query) {
        return Result.ok(knowledgeBaseService.pageKnowledgeBases(query));
    }

    @GetMapping("/{id}")
    public Result<KnowledgeBaseVO> detail(@PathVariable Long id) {
        return Result.ok(knowledgeBaseService.getDetail(id));
    }

    @PostMapping
    @Log("knowledge.kb.create")
    public Result<KnowledgeBaseVO> create(@Valid @RequestBody KnowledgeBaseCreateRequest request) {
        return Result.ok(knowledgeBaseService.create(request));
    }

    @PutMapping("/{id}")
    @Log("knowledge.kb.update")
    public Result<KnowledgeBaseVO> update(@PathVariable Long id,
                                          @Valid @RequestBody KnowledgeBaseUpdateRequest request) {
        return Result.ok(knowledgeBaseService.update(id, request));
    }

    @DeleteMapping("/{id}")
    @Log("knowledge.kb.delete")
    public Result<Void> delete(@PathVariable Long id) {
        knowledgeBaseService.delete(id);
        return Result.ok();
    }
}
