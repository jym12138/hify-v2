package com.hify.knowledge.controller;

import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import com.hify.knowledge.dto.response.DocumentSegmentDetailVO;
import com.hify.knowledge.dto.response.DocumentSegmentVO;
import com.hify.knowledge.service.DocumentSegmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分段查询接口：/api/v1/knowledge/segments（只读；分段由异步解析任务写入）。
 *
 * <p>列表只返回内容预览（大字段不全量返回），详情接口才给完整 content。</p>
 */
@RestController
@RequestMapping("/api/v1/knowledge/segments")
@RequiredArgsConstructor
public class DocumentSegmentController {

    private final DocumentSegmentService documentSegmentService;

    @GetMapping
    public Result<PageResult<DocumentSegmentVO>> page(@RequestParam("documentId") Long documentId,
                                                      @RequestParam(value = "page", defaultValue = "1") Integer page,
                                                      @RequestParam(value = "pageSize", defaultValue = "20") Integer pageSize) {
        return Result.ok(documentSegmentService.pageSegments(documentId, page, pageSize));
    }

    @GetMapping("/{id}")
    public Result<DocumentSegmentDetailVO> detail(@PathVariable Long id) {
        return Result.ok(documentSegmentService.getDetail(id));
    }
}
