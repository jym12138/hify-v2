package com.hify.knowledge.controller;

import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import com.hify.framework.log.Log;
import com.hify.knowledge.dto.request.DocumentQuery;
import com.hify.knowledge.dto.response.DocumentVO;
import com.hify.knowledge.service.DocumentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 知识库文档接口：/api/v1/knowledge/documents（上传后异步解析，状态见 DocumentStatusEnum）。
 */
@RestController
@RequestMapping("/api/v1/knowledge/documents")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documentService;

    /** 上传文档（multipart：kbId + file），返回 PENDING 状态，解析结果需轮询列表/详情 */
    @PostMapping("/upload")
    @Log("knowledge.document.upload")
    public Result<DocumentVO> upload(@RequestParam("kbId") Long kbId,
                                     @RequestParam("file") MultipartFile file) {
        return Result.ok(documentService.upload(kbId, file));
    }

    @GetMapping
    public Result<PageResult<DocumentVO>> page(@Valid DocumentQuery query) {
        return Result.ok(documentService.pageDocuments(query));
    }

    /** 详情（含分段数，可据此判断解析是否完成） */
    @GetMapping("/{id}")
    public Result<DocumentVO> detail(@PathVariable Long id) {
        return Result.ok(documentService.getDetail(id));
    }

    @DeleteMapping("/{id}")
    @Log("knowledge.document.delete")
    public Result<Void> delete(@PathVariable Long id) {
        documentService.delete(id);
        return Result.ok();
    }

    /** 重新解析（解析中不允许；用于解析失败或换分段参数后重跑） */
    @PostMapping("/{id}/reparse")
    @Log("knowledge.document.reparse")
    public Result<Void> reparse(@PathVariable Long id) {
        documentService.reparse(id);
        return Result.ok();
    }
}
