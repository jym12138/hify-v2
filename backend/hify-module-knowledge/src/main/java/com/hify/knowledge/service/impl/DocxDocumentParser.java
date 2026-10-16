package com.hify.knowledge.service.impl;

import com.hify.knowledge.enums.FileTypeEnum;
import com.hify.knowledge.enums.KnowledgeErrorCode;
import com.hify.knowledge.exception.KnowledgeException;
import com.hify.knowledge.service.DocumentParser;
import com.hify.knowledge.service.ParsedBlock;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * docx 解析（Apache POI XWPF）：按 body 顺序遍历段落与表格，识别标题样式维护标题路径。
 *
 * <p>标题层级识别顺序：样式名（Heading 1 / 标题 1 / 1）→ 无则视为正文。</p>
 */
@Slf4j
@Component
public class DocxDocumentParser implements DocumentParser {

    /** 标题样式：Heading 1 / heading1 / 标题 1 / 标题1 */
    private static final Pattern HEADING_STYLE = Pattern.compile("^(?:heading|标题)\\s*([1-6])$", Pattern.CASE_INSENSITIVE);

    @Override
    public boolean supports(FileTypeEnum fileType) {
        return fileType == FileTypeEnum.DOCX;
    }

    @Override
    public List<ParsedBlock> parse(InputStream in) {
        List<ParsedBlock> blocks = new ArrayList<>();
        TitlePathStack titlePath = new TitlePathStack();
        try (XWPFDocument document = new XWPFDocument(in)) {
            int index = 0;
            for (IBodyElement element : document.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    String text = paragraph.getText();
                    if (!StringUtils.hasText(text)) {
                        continue;
                    }
                    int level = headingLevel(paragraph);
                    if (level > 0) {
                        titlePath.push(level, text.trim());
                    }
                    blocks.add(new ParsedBlock(text.trim(), level, titlePath.path(), index++));
                } else if (element instanceof XWPFTable table) {
                    String text = tableToText(table);
                    if (StringUtils.hasText(text)) {
                        blocks.add(new ParsedBlock(text, 0, titlePath.path(), index++));
                    }
                }
            }
        } catch (Exception e) {
            throw new KnowledgeException(KnowledgeErrorCode.DOCUMENT_PARSE_FAILED,
                    "docx 解析失败: " + e.getMessage(), e);
        }
        log.debug("docx 解析完成: 块数={}", blocks.size());
        return blocks;
    }

    /** 段落标题层级：样式名匹配 Heading N / 标题 N / 单个数字；正文返回 0 */
    private int headingLevel(XWPFParagraph paragraph) {
        String style = paragraph.getStyle();
        if (!StringUtils.hasText(style)) {
            return 0;
        }
        String trimmed = style.trim();
        Matcher matcher = HEADING_STYLE.matcher(trimmed);
        if (matcher.matches()) {
            return Integer.parseInt(matcher.group(1));
        }
        if (trimmed.length() == 1 && trimmed.charAt(0) >= '1' && trimmed.charAt(0) <= '6') {
            return trimmed.charAt(0) - '0';
        }
        return 0;
    }

    /** 表格转文本：单元格以 " | " 连接，一行一条 */
    private String tableToText(XWPFTable table) {
        StringBuilder sb = new StringBuilder();
        for (XWPFTableRow row : table.getRows()) {
            List<String> cells = new ArrayList<>();
            boolean hasText = false;
            for (XWPFTableCell cell : row.getTableCells()) {
                String cellText = cell.getText() == null ? "" : cell.getText().replaceAll("\\s+", " ").trim();
                hasText |= !cellText.isEmpty();
                cells.add(cellText);
            }
            if (hasText) {
                sb.append(String.join(" | ", cells)).append('\n');
            }
        }
        return sb.toString().strip();
    }
}
