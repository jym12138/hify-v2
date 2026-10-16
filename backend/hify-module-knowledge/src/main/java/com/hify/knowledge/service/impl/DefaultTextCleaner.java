package com.hify.knowledge.service.impl;

import com.hify.knowledge.service.TextCleaner;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 默认清洗实现（tech-solutions §3.3）。
 *
 * <p>规则：去 BOM / 零宽字符 / 控制字符；全角空格归一；行内多余空白折叠；连续空行折叠；
 * 去纯页码行；去连续重复行（PDF 分页常把页眉页脚重复输出）。</p>
 *
 * <p>刻意不做激进的标点替换（避免破坏原文语义与代码块内容）。</p>
 */
@Component
public class DefaultTextCleaner implements TextCleaner {

    /** 零宽字符（BOM、零宽空格/连接符等） */
    private static final Pattern ZERO_WIDTH = Pattern.compile("[\\uFEFF\\u200B-\\u200D\\u2060]");
    /** 控制字符（保留换行与制表符） */
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n\\t]]");
    /** 纯页码行（如 "12"、"- 12 -"、"第 12 页"） */
    private static final Pattern PAGE_NUMBER_LINE = Pattern.compile("^[-—\\s]*\\d{1,4}[-—\\s]*$|^第\\s*\\d{1,4}\\s*页$");
    /** 行内连续空白 */
    private static final Pattern INLINE_BLANK = Pattern.compile("[ \\t\\u00A0]{2,}");

    @Override
    public String clean(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String normalized = CONTROL.matcher(ZERO_WIDTH.matcher(text).replaceAll("")).replaceAll("");
        normalized = normalized.replace('　', ' ').replace("\r\n", "\n").replace('\r', '\n');

        List<String> lines = new ArrayList<>();
        String previous = null;
        for (String raw : normalized.split("\n", -1)) {
            String line = INLINE_BLANK.matcher(raw).replaceAll(" ").trim();
            if (PAGE_NUMBER_LINE.matcher(line).matches()) {
                continue;
            }
            // 连续重复行（页眉/页脚跨页重复）：只保留一行
            if (line.equals(previous)) {
                continue;
            }
            lines.add(line);
            previous = line;
        }
        return collapseBlankLines(lines);
    }

    /** 折叠连续空行：最多保留一个空行，并去掉首尾空行 */
    private String collapseBlankLines(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        boolean previousBlank = true;
        for (String line : lines) {
            boolean blank = line.isEmpty();
            if (blank && previousBlank) {
                continue;
            }
            sb.append(line).append('\n');
            previousBlank = blank;
        }
        return sb.toString().strip();
    }
}
