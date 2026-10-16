package com.hify.knowledge.service;

import com.hify.knowledge.enums.FileTypeEnum;

import java.io.InputStream;
import java.util.List;

/**
 * 文档解析器：把各格式文档解析为统一的 {@link ParsedBlock} 列表（tech-solutions §3.2）。
 *
 * <p>实现按格式各一个（docx / pdf / md / txt），由 {@code DocumentProcessServiceImpl}
 * 注入全部实现后按 {@link #supports} 选择。</p>
 */
public interface DocumentParser {

    /** 是否支持该格式 */
    boolean supports(FileTypeEnum fileType);

    /**
     * 解析文档（调用方负责流的关闭）。
     *
     * @throws com.hify.knowledge.exception.KnowledgeException 解析失败（DOCUMENT_PARSE_FAILED / PDF_NO_TEXT_LAYER）
     */
    List<ParsedBlock> parse(InputStream in);
}
