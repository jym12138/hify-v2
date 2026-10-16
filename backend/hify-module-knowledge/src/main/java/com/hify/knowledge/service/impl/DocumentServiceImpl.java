package com.hify.knowledge.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.result.PageResult;
import com.hify.framework.storage.FileStorage;
import com.hify.framework.storage.FileStorageException;
import com.hify.framework.storage.StoredFile;
import com.hify.knowledge.domain.Document;
import com.hify.knowledge.domain.KnowledgeBase;
import com.hify.knowledge.dto.request.DocumentQuery;
import com.hify.knowledge.dto.response.DocumentVO;
import com.hify.knowledge.enums.DocumentStatusEnum;
import com.hify.knowledge.enums.FileTypeEnum;
import com.hify.knowledge.enums.KnowledgeBaseStatusEnum;
import com.hify.knowledge.enums.KnowledgeErrorCode;
import com.hify.knowledge.exception.KnowledgeException;
import com.hify.knowledge.mapper.DocumentMapper;
import com.hify.knowledge.mapper.DocumentSegmentMapper;
import com.hify.knowledge.mapper.KnowledgeBaseMapper;
import com.hify.knowledge.service.DocumentProcessService;
import com.hify.knowledge.service.DocumentSegmentService;
import com.hify.knowledge.service.DocumentService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 文档业务实现（上传 → 落盘 → 异步解析）。
 *
 * <p>事务边界：{@link #upload} <b>刻意不加 {@code @Transactional}</b> —— 异步解析线程需要立刻
 * 读到刚插入的文档行，若上传包在未提交的事务里，异步侧会查不到记录而直接放弃。</p>
 */
@Slf4j
@Service
public class DocumentServiceImpl extends ServiceImpl<DocumentMapper, Document> implements DocumentService {

    /** 存储子目录（与知识库业务绑定，仅允许小写字母数字与 - _） */
    private static final String STORAGE_SUB_DIR = "knowledge";

    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final DocumentSegmentMapper documentSegmentMapper;
    private final FileStorage fileStorage;
    private final DocumentProcessService documentProcessService;
    private final DocumentSegmentService documentSegmentService;
    private final long maxFileSize;

    public DocumentServiceImpl(KnowledgeBaseMapper knowledgeBaseMapper,
                               DocumentSegmentMapper documentSegmentMapper,
                               FileStorage fileStorage,
                               DocumentProcessService documentProcessService,
                               DocumentSegmentService documentSegmentService,
                               @Value("${hify.knowledge.max-file-size:20MB}") DataSize maxFileSize) {
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.documentSegmentMapper = documentSegmentMapper;
        this.fileStorage = fileStorage;
        this.documentProcessService = documentProcessService;
        this.documentSegmentService = documentSegmentService;
        this.maxFileSize = maxFileSize.toBytes();
    }

    @Override
    public DocumentVO upload(Long kbId, MultipartFile file) {
        KnowledgeBase knowledgeBase = knowledgeBaseMapper.selectById(kbId);
        if (knowledgeBase == null) {
            throw new KnowledgeException(KnowledgeErrorCode.KNOWLEDGE_BASE_NOT_FOUND, "知识库不存在: id=" + kbId);
        }
        if (!KnowledgeBaseStatusEnum.ENABLED.name().equals(knowledgeBase.getStatus())) {
            throw new KnowledgeException(KnowledgeErrorCode.KNOWLEDGE_BASE_DISABLED, "知识库已停用: id=" + kbId);
        }
        if (knowledgeBase.getEmbeddingModelId() == null) {
            throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_MODEL_NOT_CONFIGURED);
        }
        if (file == null || file.isEmpty()) {
            throw new KnowledgeException(KnowledgeErrorCode.FILE_EMPTY);
        }
        if (file.getSize() > maxFileSize) {
            throw new KnowledgeException(KnowledgeErrorCode.FILE_TOO_LARGE,
                    "文件超出大小限制: " + file.getSize() + " 字节 > " + maxFileSize + " 字节");
        }
        String originalName = file.getOriginalFilename();
        FileTypeEnum fileType = FileTypeEnum.fromFileName(originalName);
        if (fileType == null) {
            throw new KnowledgeException(KnowledgeErrorCode.FILE_TYPE_UNSUPPORTED,
                    "不支持的文档格式: " + originalName + "，仅支持 " + FileTypeEnum.supportedExtensions());
        }

        StoredFile stored = store(file, originalName);
        Document document = new Document();
        document.setKbId(kbId);
        document.setName(StringUtils.hasText(originalName) ? originalName : "未命名." + fileType.getExtension());
        document.setFilePath(stored.relativePath());
        document.setFileType(fileType.getExtension());
        document.setFileSize(stored.size());
        document.setStatus(DocumentStatusEnum.PENDING.name());
        save(document);

        // 跨 bean 调用，@Async 才生效（同类自调用不走代理）；解析失败只落状态，不影响上传返回
        documentProcessService.processAsync(document.getId());
        log.info("上传文档: id={}, kbId={}, name={}, size={}, type={}",
                document.getId(), kbId, document.getName(), stored.size(), fileType.getExtension());
        return toVO(document);
    }

    @Override
    public PageResult<DocumentVO> pageDocuments(DocumentQuery query) {
        int page = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : query.getPageSize();

        LambdaQueryWrapper<Document> wrapper = new LambdaQueryWrapper<Document>()
                .eq(Document::getKbId, query.getKbId())
                .like(StringUtils.hasText(query.getKeyword()), Document::getName, query.getKeyword())
                .eq(StringUtils.hasText(query.getStatus()), Document::getStatus, query.getStatus())
                .orderByDesc(Document::getCreateTime);

        Page<Document> result = page(new Page<>(page, pageSize), wrapper);
        List<Document> records = result.getRecords();
        // 一次 GROUP BY 取回本页分段数（列表页要展示解析产出的分段量，逐行 count 会 N+1）
        Map<Long, Long> segmentCounts = documentSegmentService.countByDocuments(
                records.stream().map(Document::getId).toList());
        List<DocumentVO> list = new ArrayList<>(records.size());
        for (Document document : records) {
            DocumentVO vo = toVO(document);
            vo.setSegmentCount(segmentCounts.getOrDefault(document.getId(), 0L));
            list.add(vo);
        }
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public DocumentVO getDetail(Long id) {
        Document document = getExisting(id);
        DocumentVO vo = toVO(document);
        vo.setSegmentCount(documentSegmentService.countByDocument(id));
        return vo;
    }

    @Override
    public void delete(Long id) {
        Document document = getExisting(id);
        if (DocumentStatusEnum.PROCESSING.name().equals(document.getStatus())) {
            // 解析中的任务随后会写入分段，删除会留下孤儿分段
            throw new KnowledgeException(KnowledgeErrorCode.DOCUMENT_STATUS_INVALID,
                    "文档正在解析中，请稍后再删除: id=" + id);
        }
        removeById(id);
        int segments = documentSegmentMapper.physicalDeleteByDocumentId(id);
        fileStorage.delete(document.getFilePath());   // best-effort，失败只告警
        log.info("删除文档: id={}, name={}, 清理分段={}", id, document.getName(), segments);
    }

    @Override
    public void reparse(Long id) {
        Document document = getExisting(id);
        if (DocumentStatusEnum.PROCESSING.name().equals(document.getStatus())) {
            throw new KnowledgeException(KnowledgeErrorCode.DOCUMENT_STATUS_INVALID,
                    "文档正在解析中，请稍后再试: id=" + id);
        }
        // CAS 置回 PENDING：条件更新失败说明状态被并发改动，交给调用方重试
        if (baseMapper.markPending(id) == 0) {
            throw new KnowledgeException(KnowledgeErrorCode.DOCUMENT_STATUS_INVALID,
                    "文档当前状态不允许重新解析: id=" + id);
        }
        documentProcessService.processAsync(id);
        log.info("触发重新解析: id={}, name={}", id, document.getName());
    }

    /** 落盘；存储层异常统一收敛为 4009 */
    private StoredFile store(MultipartFile file, String originalName) {
        try (InputStream in = file.getInputStream()) {
            return fileStorage.store(in, originalName, STORAGE_SUB_DIR);
        } catch (FileStorageException e) {
            throw new KnowledgeException(KnowledgeErrorCode.FILE_STORE_FAILED, "文件存储失败: " + e.getMessage(), e);
        } catch (IOException e) {
            throw new KnowledgeException(KnowledgeErrorCode.FILE_STORE_FAILED, "文件读取失败: " + e.getMessage(), e);
        }
    }

    private Document getExisting(Long id) {
        Document document = getById(id);
        if (document == null) {
            throw new KnowledgeException(KnowledgeErrorCode.DOCUMENT_NOT_FOUND, "文档不存在: id=" + id);
        }
        return document;
    }

    private DocumentVO toVO(Document document) {
        DocumentVO vo = new DocumentVO();
        vo.setId(document.getId());
        vo.setKbId(document.getKbId());
        vo.setName(document.getName());
        vo.setFileType(document.getFileType());
        vo.setFileSize(document.getFileSize());
        vo.setStatus(document.getStatus());
        vo.setErrorMsg(document.getErrorMsg());
        vo.setCreateTime(document.getCreateTime());
        vo.setUpdateTime(document.getUpdateTime());
        return vo;
    }
}
