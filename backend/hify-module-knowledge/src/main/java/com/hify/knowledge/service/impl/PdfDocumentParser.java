package com.hify.knowledge.service.impl;

import com.hify.knowledge.enums.FileTypeEnum;
import com.hify.knowledge.enums.KnowledgeErrorCode;
import com.hify.knowledge.exception.KnowledgeException;
import com.hify.knowledge.service.DocumentParser;
import com.hify.knowledge.service.ParsedBlock;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * pdf 解析（PDFBox）：按页提取文本，页码写入 {@code pageOrOffset} 供溯源。
 *
 * <p><b>扫描件（无文本层）不支持</b>：全文有效字符过少时抛
 * {@link KnowledgeErrorCode#PDF_NO_TEXT_LAYER}，由异步任务落到文档 error_msg 提示用户。</p>
 */
@Slf4j
@Component
public class PdfDocumentParser implements DocumentParser {

    /** 全文有效字符数低于该值视为无文本层（扫描件） */
    private static final int MIN_TEXT_LENGTH = 50;

    @Override
    public boolean supports(FileTypeEnum fileType) {
        return fileType == FileTypeEnum.PDF;
    }

    @Override
    public List<ParsedBlock> parse(InputStream in) {
        List<ParsedBlock> blocks = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(in.readAllBytes())) {
            PDFTextStripper stripper = new PDFTextStripper();
            int pages = document.getNumberOfPages();
            int textLength = 0;
            for (int page = 1; page <= pages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(document);
                if (StringUtils.hasText(text)) {
                    blocks.add(new ParsedBlock(text.strip(), 0, "", page));
                    textLength += text.strip().length();
                }
            }
            if (textLength < MIN_TEXT_LENGTH) {
                throw new KnowledgeException(KnowledgeErrorCode.PDF_NO_TEXT_LAYER);
            }
            log.debug("pdf 解析完成: 页数={}, 块数={}", pages, blocks.size());
            return blocks;
        } catch (KnowledgeException e) {
            throw e;
        } catch (Exception e) {
            throw new KnowledgeException(KnowledgeErrorCode.DOCUMENT_PARSE_FAILED,
                    "pdf 解析失败: " + e.getMessage(), e);
        }
    }
}
