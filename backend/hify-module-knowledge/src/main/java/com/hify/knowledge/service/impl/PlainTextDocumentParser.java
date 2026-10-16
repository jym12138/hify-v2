package com.hify.knowledge.service.impl;

import com.hify.knowledge.enums.FileTypeEnum;
import com.hify.knowledge.enums.KnowledgeErrorCode;
import com.hify.knowledge.exception.KnowledgeException;
import com.hify.knowledge.service.DocumentParser;
import com.hify.knowledge.service.ParsedBlock;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 纯文本解析：按空行分段，无标题层级。
 */
@Component
public class PlainTextDocumentParser implements DocumentParser {

    @Override
    public boolean supports(FileTypeEnum fileType) {
        return fileType == FileTypeEnum.TEXT;
    }

    @Override
    public List<ParsedBlock> parse(InputStream in) {
        try {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            List<ParsedBlock> blocks = new ArrayList<>();
            int index = 0;
            for (String paragraph : text.split("\n\\s*\n")) {
                if (StringUtils.hasText(paragraph)) {
                    blocks.add(new ParsedBlock(paragraph.strip(), 0, "", index++));
                }
            }
            return blocks;
        } catch (Exception e) {
            throw new KnowledgeException(KnowledgeErrorCode.DOCUMENT_PARSE_FAILED,
                    "txt 解析失败: " + e.getMessage(), e);
        }
    }
}
