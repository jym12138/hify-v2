package com.hify.knowledge.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.result.PageResult;
import com.hify.knowledge.domain.Document;
import com.hify.knowledge.domain.KnowledgeBase;
import com.hify.knowledge.dto.request.KnowledgeBaseCreateRequest;
import com.hify.knowledge.dto.request.KnowledgeBaseQuery;
import com.hify.knowledge.dto.request.KnowledgeBaseUpdateRequest;
import com.hify.knowledge.dto.response.KnowledgeBaseVO;
import com.hify.knowledge.enums.KnowledgeBaseStatusEnum;
import com.hify.knowledge.enums.KnowledgeErrorCode;
import com.hify.knowledge.exception.KnowledgeException;
import com.hify.knowledge.mapper.DocumentMapper;
import com.hify.knowledge.mapper.DocumentSegmentMapper;
import com.hify.knowledge.mapper.KnowledgeBaseMapper;
import com.hify.knowledge.service.KnowledgeBaseService;
import com.hify.llm.dto.response.ModelVO;
import com.hify.llm.service.ModelService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 知识库管理实现。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeBaseServiceImpl extends ServiceImpl<KnowledgeBaseMapper, KnowledgeBase>
        implements KnowledgeBaseService {

    private static final int DEFAULT_CHUNK_SIZE = 500;
    private static final int DEFAULT_CHUNK_OVERLAP = 100;
    private static final int DEFAULT_TOP_K = 5;
    private static final double DEFAULT_THRESHOLD = 0.5;

    /** 跨模块调用 llm：只允许注入 service 接口、只引 dto（code-organization §3） */
    private static final String EMBEDDING_MODEL_TYPE = "EMBEDDING";

    private final ModelService modelService;
    private final DocumentMapper documentMapper;
    private final DocumentSegmentMapper documentSegmentMapper;

    @Override
    public PageResult<KnowledgeBaseVO> pageKnowledgeBases(KnowledgeBaseQuery query) {
        int page = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : query.getPageSize();

        LambdaQueryWrapper<KnowledgeBase> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(query.getKeyword())) {
            wrapper.like(KnowledgeBase::getName, query.getKeyword());
        }
        if (StringUtils.hasText(query.getStatus())) {
            wrapper.eq(KnowledgeBase::getStatus, query.getStatus());
        }
        wrapper.orderByDesc(KnowledgeBase::getCreateTime);

        Page<KnowledgeBase> result = page(new Page<>(page, pageSize), wrapper);
        List<KnowledgeBaseVO> list = result.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public KnowledgeBaseVO create(KnowledgeBaseCreateRequest request) {
        checkEmbeddingModel(request.getEmbeddingModelId());

        KnowledgeBase knowledgeBase = new KnowledgeBase();
        knowledgeBase.setName(request.getName());
        knowledgeBase.setDescription(request.getDescription());
        knowledgeBase.setEmbeddingModelId(request.getEmbeddingModelId());
        knowledgeBase.setChunkSize(request.getChunkSize() == null ? DEFAULT_CHUNK_SIZE : request.getChunkSize());
        knowledgeBase.setChunkOverlap(request.getChunkOverlap() == null ? DEFAULT_CHUNK_OVERLAP : request.getChunkOverlap());
        knowledgeBase.setTopK(request.getTopK() == null ? DEFAULT_TOP_K : request.getTopK());
        knowledgeBase.setThreshold(request.getThreshold() == null ? DEFAULT_THRESHOLD : request.getThreshold());
        knowledgeBase.setStatus(KnowledgeBaseStatusEnum.ENABLED.name());
        save(knowledgeBase);

        log.info("创建知识库: id={}, name={}, embeddingModelId={}", knowledgeBase.getId(),
                knowledgeBase.getName(), knowledgeBase.getEmbeddingModelId());
        return toVO(knowledgeBase);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public KnowledgeBaseVO update(Long id, KnowledgeBaseUpdateRequest request) {
        KnowledgeBase knowledgeBase = getExisting(id);
        checkEmbeddingModel(request.getEmbeddingModelId());
        if (!request.getEmbeddingModelId().equals(knowledgeBase.getEmbeddingModelId())) {
            // 换模型后旧向量与新模型不同源，检索质量不可靠；本轮只提示，重嵌入流程待后续
            log.warn("知识库更换向量化模型，已有分段需重新解析: kbId={}, {} -> {}", id,
                    knowledgeBase.getEmbeddingModelId(), request.getEmbeddingModelId());
        }

        knowledgeBase.setName(request.getName());
        knowledgeBase.setDescription(request.getDescription());
        knowledgeBase.setEmbeddingModelId(request.getEmbeddingModelId());
        knowledgeBase.setChunkSize(request.getChunkSize() == null ? DEFAULT_CHUNK_SIZE : request.getChunkSize());
        knowledgeBase.setChunkOverlap(request.getChunkOverlap() == null ? DEFAULT_CHUNK_OVERLAP : request.getChunkOverlap());
        knowledgeBase.setTopK(request.getTopK() == null ? DEFAULT_TOP_K : request.getTopK());
        knowledgeBase.setThreshold(request.getThreshold() == null ? DEFAULT_THRESHOLD : request.getThreshold());
        updateById(knowledgeBase);
        return toVO(knowledgeBase);
    }

    @Override
    public KnowledgeBaseVO getDetail(Long id) {
        return toVO(getExisting(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        KnowledgeBase knowledgeBase = getExisting(id);
        removeById(knowledgeBase.getId());
        // 文档逻辑删（保留记录便于排查），分段是派生数据物理删（避免表与 HNSW 索引膨胀）
        documentMapper.delete(new LambdaQueryWrapper<Document>().eq(Document::getKbId, id));
        int segments = documentSegmentMapper.physicalDeleteByKbId(id);
        // 磁盘文件刻意保留：删除不可逆，文件由运维按需清理
        log.info("删除知识库: id={}, name={}, 清理分段={}", id, knowledgeBase.getName(), segments);
    }

    private KnowledgeBase getExisting(Long id) {
        KnowledgeBase knowledgeBase = getById(id);
        if (knowledgeBase == null) {
            throw new KnowledgeException(KnowledgeErrorCode.KNOWLEDGE_BASE_NOT_FOUND, "知识库不存在: id=" + id);
        }
        return knowledgeBase;
    }

    /** 校验向量化模型存在、启用且为 EMBEDDING 类型（跨模块只调 llm 的 ModelService 接口） */
    private void checkEmbeddingModel(Long embeddingModelId) {
        ModelVO model = modelService.getById(embeddingModelId);
        if (model == null) {
            throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_MODEL_UNAVAILABLE,
                    "向量化模型不存在: id=" + embeddingModelId);
        }
        if (!EMBEDDING_MODEL_TYPE.equals(model.getModelType())) {
            throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_MODEL_UNAVAILABLE,
                    "模型不是 EMBEDDING 类型: id=" + embeddingModelId + ", modelType=" + model.getModelType());
        }
        if (!KnowledgeBaseStatusEnum.ENABLED.name().equals(model.getStatus())) {
            throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_MODEL_UNAVAILABLE,
                    "向量化模型已停用: id=" + embeddingModelId);
        }
    }

    private KnowledgeBaseVO toVO(KnowledgeBase knowledgeBase) {
        KnowledgeBaseVO vo = new KnowledgeBaseVO();
        vo.setId(knowledgeBase.getId());
        vo.setName(knowledgeBase.getName());
        vo.setDescription(knowledgeBase.getDescription());
        vo.setEmbeddingModelId(knowledgeBase.getEmbeddingModelId());
        vo.setChunkSize(knowledgeBase.getChunkSize());
        vo.setChunkOverlap(knowledgeBase.getChunkOverlap());
        vo.setTopK(knowledgeBase.getTopK());
        vo.setThreshold(knowledgeBase.getThreshold());
        vo.setStatus(knowledgeBase.getStatus());
        vo.setCreateTime(knowledgeBase.getCreateTime());
        vo.setUpdateTime(knowledgeBase.getUpdateTime());
        return vo;
    }
}
