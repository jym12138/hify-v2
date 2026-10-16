package com.hify.knowledge.controller;

import com.hify.common.result.Result;
import com.hify.knowledge.dto.request.RetrievalRequest;
import com.hify.knowledge.dto.response.RetrievalHitVO;
import com.hify.knowledge.service.RetrievalHit;
import com.hify.knowledge.service.RetrievalService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识检索接口：/api/v1/knowledge/retrieval/search。
 *
 * <p>本轮作为检索能力的验证入口；下一轮 chat 接入 RAG 时直接调 {@link RetrievalService}，
 * 不再绕 HTTP。</p>
 */
@RestController
@RequestMapping("/api/v1/knowledge/retrieval")
@RequiredArgsConstructor
public class RetrievalController {

    private final RetrievalService retrievalService;

    /** 检索：无命中返回空列表（不报错），由调用方决定是否拼 RAG 上下文 */
    @PostMapping("/search")
    public Result<List<RetrievalHitVO>> search(@Valid @RequestBody RetrievalRequest request) {
        List<RetrievalHit> hits = retrievalService.retrieve(request.getKbIds(), request.getQuery(),
                request.getTopK(), request.getThreshold(), request.getPerDocumentLimit());
        return Result.ok(hits.stream().map(this::toVO).toList());
    }

    private RetrievalHitVO toVO(RetrievalHit hit) {
        RetrievalHitVO vo = new RetrievalHitVO();
        vo.setSegmentId(hit.segmentId());
        vo.setKbId(hit.kbId());
        vo.setDocumentId(hit.documentId());
        vo.setDocumentName(hit.documentName());
        vo.setChunkIndex(hit.chunkIndex());
        vo.setTitlePath(hit.titlePath());
        vo.setContent(hit.content());
        vo.setScore(hit.score());
        return vo;
    }
}
