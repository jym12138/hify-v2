package com.hify.knowledge.service.impl;

import com.hify.knowledge.enums.FileTypeEnum;
import com.hify.knowledge.enums.KnowledgeErrorCode;
import com.hify.knowledge.exception.KnowledgeException;
import com.hify.knowledge.service.DocumentParser;
import com.hify.knowledge.service.ParsedBlock;
import com.vladsch.flexmark.ast.Heading;
import com.vladsch.flexmark.ast.ListBlock;
import com.vladsch.flexmark.ast.ThematicBreak;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.ast.Node;
import com.vladsch.flexmark.util.ast.TextCollectingVisitor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * markdown 解析（flexmark）：解析 AST，按标题 / 段落 / 列表项提取文本块。
 */
@Slf4j
@Component
public class MarkdownDocumentParser implements DocumentParser {

    private final Parser parser = Parser.builder().build();

    @Override
    public boolean supports(FileTypeEnum fileType) {
        return fileType == FileTypeEnum.MARKDOWN;
    }

    @Override
    public List<ParsedBlock> parse(InputStream in) {
        try {
            String markdown = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Node root = parser.parse(markdown);
            List<ParsedBlock> blocks = new ArrayList<>();
            TitlePathStack titlePath = new TitlePathStack();
            int[] index = {0};
            for (Node node = root.getFirstChild(); node != null; node = node.getNext()) {
                appendNode(node, blocks, titlePath, index);
            }
            log.debug("markdown 解析完成: 块数={}", blocks.size());
            return blocks;
        } catch (Exception e) {
            throw new KnowledgeException(KnowledgeErrorCode.DOCUMENT_PARSE_FAILED,
                    "markdown 解析失败: " + e.getMessage(), e);
        }
    }

    /** 顶层节点 → 块；标题更新标题路径，列表展开为逐项块 */
    private void appendNode(Node node, List<ParsedBlock> blocks, TitlePathStack titlePath, int[] index) {
        if (node instanceof Heading heading) {
            String text = collectText(heading);
            if (!StringUtils.hasText(text)) {
                return;
            }
            titlePath.push(heading.getLevel(), text);
            blocks.add(new ParsedBlock(text, heading.getLevel(), titlePath.path(), index[0]++));
            return;
        }
        if (node instanceof ThematicBreak) {
            return;
        }
        if (node instanceof ListBlock listBlock) {
            for (Node item = listBlock.getFirstChild(); item != null; item = item.getNext()) {
                addTextBlock(item, blocks, titlePath, index);
            }
            return;
        }
        addTextBlock(node, blocks, titlePath, index);
    }

    private void addTextBlock(Node node, List<ParsedBlock> blocks, TitlePathStack titlePath, int[] index) {
        String text = collectText(node);
        if (StringUtils.hasText(text)) {
            blocks.add(new ParsedBlock(text, 0, titlePath.path(), index[0]++));
        }
    }

    private String collectText(Node node) {
        return new TextCollectingVisitor().collectAndGetText(node).trim();
    }
}
