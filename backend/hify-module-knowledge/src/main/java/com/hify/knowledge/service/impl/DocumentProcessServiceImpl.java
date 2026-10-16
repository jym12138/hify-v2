package com.hify.knowledge.service.impl;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.hify.framework.storage.FileStorage;
import com.hify.framework.storage.FileStorageException;
import com.hify.knowledge.domain.Document;
import com.hify.knowledge.domain.DocumentSegment;
import com.hify.knowledge.domain.KnowledgeBase;
import com.hify.knowledge.enums.FileTypeEnum;
import com.hify.knowledge.enums.KnowledgeErrorCode;
import com.hify.knowledge.exception.KnowledgeException;
import com.hify.knowledge.mapper.DocumentMapper;
import com.hify.knowledge.mapper.KnowledgeBaseMapper;
import com.hify.knowledge.service.Chunk;
import com.hify.knowledge.service.ChunkingOptions;
import com.hify.knowledge.service.ChunkingStrategy;
import com.hify.knowledge.service.DocumentParser;
import com.hify.knowledge.service.DocumentProcessService;
import com.hify.knowledge.service.DocumentSegmentService;
import com.hify.knowledge.service.EmbeddingService;
import com.hify.knowledge.service.ParsedBlock;
import com.hify.knowledge.service.TextCleaner;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 文档异步处理实现（tech-solutions §3.1 链路：解析 → 清洗 → 分段 → embedding → 入库）。
 *
 * <p>关键约定：</p>
 * <ul>
 *   <li><b>并发保护</b>：{@code markProcessing} 条件更新（PENDING/FAILED → PROCESSING）抢占，
 *       返回 0 行说明已被其它线程处理，直接返回，无需分布式锁；</li>
 *   <li><b>事务边界</b>：本方法<b>不</b>开事务（embedding 网络调用可能数十秒，长事务会占满连接池），
 *       仅「删旧段 + 批量插新段」通过 {@link DocumentSegmentService} 的短事务完成；</li>
 *   <li><b>失败处理</b>：异常统一落 kb_document.error_msg，状态置 FAILED，用户可重新解析；</li>
 *   <li><b>幂等</b>：重解析先物理删除该文档旧分段，chunk_index 始终从 0 连续。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentProcessServiceImpl implements DocumentProcessService {

    /** error_msg 入库截断长度 */
    private static final int ERROR_MSG_MAX_LENGTH = 500;

    private final DocumentMapper documentMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final FileStorage fileStorage;
    private final List<DocumentParser> documentParsers;
    private final TextCleaner textCleaner;
    private final ChunkingStrategy chunkingStrategy;
    private final EmbeddingService embeddingService;
    private final DocumentSegmentService documentSegmentService;

    @Async("asyncExecutor")
    @Override
    public void processAsync(Long documentId) {
        // CAS 抢占：只有 PENDING / FAILED 能被抢到，重复触发直接放弃
        if (documentMapper.markProcessing(documentId) == 0) {
            log.info("文档解析已被抢占或状态不允许，跳过: documentId={}", documentId);
            return;
        }
        long startMs = System.currentTimeMillis();
        try {
            Document document = documentMapper.selectById(documentId);
            if (document == null) {
                log.warn("文档不存在（可能已删除），放弃解析: documentId={}", documentId);
                return;
            }
            KnowledgeBase knowledgeBase = knowledgeBaseMapper.selectById(document.getKbId());
            if (knowledgeBase == null) {
                throw new KnowledgeException(KnowledgeErrorCode.KNOWLEDGE_BASE_NOT_FOUND,
                        "知识库不存在: id=" + document.getKbId());
            }
            if (knowledgeBase.getEmbeddingModelId() == null) {
                throw new KnowledgeException(KnowledgeErrorCode.EMBEDDING_MODEL_NOT_CONFIGURED);
            }

            List<ParsedBlock> blocks = parse(document);
            List<ParsedBlock> cleaned = clean(blocks);
            if (cleaned.isEmpty()) {
                throw new KnowledgeException(KnowledgeErrorCode.DOCUMENT_NO_TEXT);
            }

            ChunkingOptions options = ChunkingOptions.of(knowledgeBase.getChunkSize(), knowledgeBase.getChunkOverlap());
            List<Chunk> chunks = chunkingStrategy.chunk(cleaned, options);
            if (chunks.isEmpty()) {
                throw new KnowledgeException(KnowledgeErrorCode.DOCUMENT_NO_TEXT);
            }

            List<float[]> vectors = embeddingService.embedBatch(knowledgeBase.getEmbeddingModelId(),
                    chunks.stream().map(Chunk::content).toList());

            documentSegmentService.replaceSegments(knowledgeBase.getId(), documentId,
                    toSegments(knowledgeBase.getId(), documentId, chunks, vectors));
            documentMapper.markSuccess(documentId);

            log.info("文档解析完成: documentId={}, 分段={}, 耗时={}ms",
                    documentId, chunks.size(), System.currentTimeMillis() - startMs);
        } catch (Exception e) {
            log.error("文档解析失败: documentId={}", documentId, e);
            documentMapper.markFailed(documentId, truncate(e.getMessage()));
        }
    }

    /** 按扩展名选择解析器并解析（文件流用 try-with-resources 关闭） */
    private List<ParsedBlock> parse(Document document) {
        FileTypeEnum fileType = FileTypeEnum.fromFileName(document.getName());
        if (fileType == null) {
            throw new KnowledgeException(KnowledgeErrorCode.FILE_TYPE_UNSUPPORTED,
                    "不支持的文档格式: " + document.getName());
        }
        DocumentParser parser = documentParsers.stream()
                .filter(candidate -> candidate.supports(fileType))
                .findFirst()
                .orElseThrow(() -> new KnowledgeException(KnowledgeErrorCode.FILE_TYPE_UNSUPPORTED,
                        "没有可用的解析器: " + fileType.getExtension()));
        try (InputStream in = fileStorage.open(document.getFilePath())) {
            return parser.parse(in);
        } catch (KnowledgeException e) {
            throw e;
        } catch (FileStorageException e) {
            throw new KnowledgeException(KnowledgeErrorCode.FILE_STORE_FAILED,
                    "文档文件读取失败: " + document.getFilePath(), e);
        } catch (Exception e) {
            throw new KnowledgeException(KnowledgeErrorCode.DOCUMENT_PARSE_FAILED,
                    "文档解析失败: " + e.getMessage(), e);
        }
    }

    /** 清洗：逐块清洗并丢弃清洗后为空的块 */
    private List<ParsedBlock> clean(List<ParsedBlock> blocks) {
        List<ParsedBlock> cleaned = new ArrayList<>(blocks.size());
        for (ParsedBlock block : blocks) {
            String text = textCleaner.clean(block.text());
            if (StringUtils.hasText(text)) {
                cleaned.add(new ParsedBlock(text, block.headingLevel(), block.titlePath(), block.pageOrOffset()));
            }
        }
        return cleaned;
    }

    /**
     * 组装分段实体：自定义 XML 插入不走 MyBatis-Plus 的主键分配与公共字段填充，
     * 因此 id / createTime / updateTime 在此显式赋值（createBy 异步线程无登录态，留空）。
     */
    private List<DocumentSegment> toSegments(Long kbId, Long documentId, List<Chunk> chunks, List<float[]> vectors) {
        LocalDateTime now = LocalDateTime.now();
        List<DocumentSegment> segments = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            Chunk chunk = chunks.get(i);
            DocumentSegment segment = new DocumentSegment();
            segment.setId(IdWorker.getId());
            segment.setKbId(kbId);
            segment.setDocumentId(documentId);
            segment.setChunkIndex(chunk.chunkIndex());
            segment.setContent(chunk.content());
            segment.setTitlePath(chunk.titlePath());
            segment.setTokenCount(chunk.tokenCount());
            segment.setCharOffset(chunk.charOffset());
            segment.setEmbeddingVector(PgVectorCodec.toLiteral(vectors.get(i)));
            segment.setCreateTime(now);
            segment.setUpdateTime(now);
            segments.add(segment);
        }
        return segments;
    }

    private String truncate(String message) {
        String text = StringUtils.hasText(message) ? message : KnowledgeErrorCode.DOCUMENT_PARSE_FAILED.getMessage();
        return text.length() <= ERROR_MSG_MAX_LENGTH ? text : text.substring(0, ERROR_MSG_MAX_LENGTH);
    }
}
