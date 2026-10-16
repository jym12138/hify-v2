package com.hify.knowledge.service;

import com.hify.common.result.PageResult;
import com.hify.knowledge.domain.DocumentSegment;
import com.hify.knowledge.dto.response.DocumentSegmentDetailVO;
import com.hify.knowledge.dto.response.DocumentSegmentVO;

import java.util.List;
import java.util.Map;

/**
 * 文档分段业务。
 */
public interface DocumentSegmentService {

    /**
     * 用新分段替换某文档的全部旧分段（先物理删后批量插，同一事务）。
     *
     * <p>独立成 bean 的原因：异步解析任务内部需要「短事务」，而 {@code @Transactional}
     * 在同类自调用下不生效，必须由外部 bean 调用（code-organization §5）。</p>
     */
    void replaceSegments(Long kbId, Long documentId, List<DocumentSegment> segments);

    /** 分段分页（只带内容预览，不含向量） */
    PageResult<DocumentSegmentVO> pageSegments(Long documentId, Integer page, Integer pageSize);

    /** 分段详情（含完整内容与文档名） */
    DocumentSegmentDetailVO getDetail(Long id);

    /** 某文档的分段数 */
    long countByDocument(Long documentId);

    /**
     * 批量统计多个文档的分段数（文档列表页一次 GROUP BY 取回，避免逐行 count 的 N+1）。
     *
     * @return documentId → 分段数；无分段的文档不会出现在结果中，调用方按 0 处理
     */
    Map<Long, Long> countByDocuments(List<Long> documentIds);
}
