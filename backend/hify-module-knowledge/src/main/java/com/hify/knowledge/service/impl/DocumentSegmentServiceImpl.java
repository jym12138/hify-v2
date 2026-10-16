package com.hify.knowledge.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.result.PageResult;
import com.hify.knowledge.domain.Document;
import com.hify.knowledge.domain.DocumentSegment;
import com.hify.knowledge.dto.response.DocumentSegmentDetailVO;
import com.hify.knowledge.dto.response.DocumentSegmentVO;
import com.hify.knowledge.enums.KnowledgeErrorCode;
import com.hify.knowledge.exception.KnowledgeException;
import com.hify.knowledge.mapper.DocumentMapper;
import com.hify.knowledge.mapper.DocumentSegmentMapper;
import com.hify.knowledge.service.DocumentSegmentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 分段业务实现。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentSegmentServiceImpl extends ServiceImpl<DocumentSegmentMapper, DocumentSegment>
        implements DocumentSegmentService {

    /** 批量插入行数（多值 INSERT，控制单条 SQL 体量与事务时长） */
    private static final int INSERT_BATCH_SIZE = 100;

    /** 列表预览长度（大字段 content 只取前缀，见 db-standards） */
    private static final int PREVIEW_LENGTH = 200;

    private final DocumentMapper documentMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void replaceSegments(Long kbId, Long documentId, List<DocumentSegment> segments) {
        // 先物理删旧段再插新段，同一事务：重试不会留下重复分段，失败回滚不留半成品
        int deleted = baseMapper.physicalDeleteByDocumentId(documentId);
        for (int offset = 0; offset < segments.size(); offset += INSERT_BATCH_SIZE) {
            List<DocumentSegment> batch = segments.subList(offset,
                    Math.min(segments.size(), offset + INSERT_BATCH_SIZE));
            baseMapper.insertBatchWithEmbedding(batch);
        }
        log.info("分段入库: documentId={}, 清理旧段={}, 写入新段={}", documentId, deleted, segments.size());
    }

    @Override
    public PageResult<DocumentSegmentVO> pageSegments(Long documentId, Integer pageNo, Integer pageSize) {
        int page = (pageNo == null || pageNo < 1) ? 1 : pageNo;
        int size = (pageSize == null || pageSize < 1) ? 20 : pageSize;

        // 显式列清单：不带向量（实体未映射 embedding），content 只取前 200 字预览
        QueryWrapper<DocumentSegment> wrapper = new QueryWrapper<DocumentSegment>()
                .select("id", "document_id", "chunk_index", "title_path", "token_count", "char_offset",
                        "left(content, " + PREVIEW_LENGTH + ") AS content", "create_time")
                .eq("document_id", documentId)
                .orderByAsc("chunk_index");
        Page<DocumentSegment> result = page(new Page<>(page, size), wrapper);

        List<DocumentSegmentVO> list = new ArrayList<>(result.getRecords().size());
        for (DocumentSegment segment : result.getRecords()) {
            DocumentSegmentVO vo = new DocumentSegmentVO();
            vo.setId(segment.getId());
            vo.setDocumentId(segment.getDocumentId());
            vo.setChunkIndex(segment.getChunkIndex());
            vo.setTitlePath(segment.getTitlePath());
            vo.setTokenCount(segment.getTokenCount());
            vo.setCharOffset(segment.getCharOffset());
            vo.setContentPreview(segment.getContent());
            vo.setCreateTime(segment.getCreateTime());
            list.add(vo);
        }
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public DocumentSegmentDetailVO getDetail(Long id) {
        DocumentSegment segment = getById(id);
        if (segment == null) {
            throw new KnowledgeException(KnowledgeErrorCode.SEGMENT_NOT_FOUND, "分段不存在: id=" + id);
        }
        DocumentSegmentDetailVO vo = new DocumentSegmentDetailVO();
        vo.setId(segment.getId());
        vo.setKbId(segment.getKbId());
        vo.setDocumentId(segment.getDocumentId());
        vo.setChunkIndex(segment.getChunkIndex());
        vo.setTitlePath(segment.getTitlePath());
        vo.setTokenCount(segment.getTokenCount());
        vo.setCharOffset(segment.getCharOffset());
        vo.setContent(segment.getContent());
        vo.setCreateTime(segment.getCreateTime());

        Document document = documentMapper.selectById(segment.getDocumentId());
        vo.setDocumentName(document == null ? null : document.getName());
        return vo;
    }

    @Override
    public long countByDocument(Long documentId) {
        return count(new LambdaQueryWrapper<DocumentSegment>().eq(DocumentSegment::getDocumentId, documentId));
    }

    @Override
    public Map<Long, Long> countByDocuments(List<Long> documentIds) {
        if (CollectionUtils.isEmpty(documentIds)) {
            return Map.of();
        }
        // 别名刻意用全小写：PG 对未加引号的别名会折成小写，Map 的 key 取自 ResultSet 列标签
        QueryWrapper<DocumentSegment> wrapper = new QueryWrapper<DocumentSegment>()
                .select("document_id", "count(*) as cnt")
                .in("document_id", documentIds)
                .groupBy("document_id");
        Map<Long, Long> counts = new HashMap<>();
        for (Map<String, Object> row : listMaps(wrapper)) {
            Object documentId = row.get("document_id");
            Object cnt = row.get("cnt");
            if (documentId instanceof Number id && cnt instanceof Number total) {
                counts.put(id.longValue(), total.longValue());
            }
        }
        return counts;
    }
}
