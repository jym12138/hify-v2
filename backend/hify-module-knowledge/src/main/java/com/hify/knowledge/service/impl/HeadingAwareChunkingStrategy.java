package com.hify.knowledge.service.impl;

import com.hify.common.util.TokenEstimator;
import com.hify.knowledge.service.Chunk;
import com.hify.knowledge.service.ChunkingOptions;
import com.hify.knowledge.service.ChunkingStrategy;
import com.hify.knowledge.service.ParsedBlock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 标题聚合 + 句子边界 + 重叠窗口的分段策略（tech-solutions §3.4）。
 *
 * <p>算法：</p>
 * <ol>
 *   <li><b>标题聚合</b>：按 {@code titlePath} 把解析块合并为语义段（同一标题下的内容不拆散）；</li>
 *   <li>段内按 <b>句子边界</b>（。！？；.!?; 换行）切句，贪心累加至接近 chunkSize，不切半句；</li>
 *   <li>超长单句（无标点的长文本）按字符比例硬切兜底，保证不产生超过 chunkSize 的块；</li>
 *   <li><b>重叠窗口</b>：新块开头回带上一块末尾累计不超过 chunkOverlap 的整句，保持跨块语义连续；</li>
 *   <li>丢弃小于 minChunkSize 的碎片块（全篇仅一块时保留），最后重排 chunkIndex 保证从 0 连续。</li>
 * </ol>
 *
 * <p>token 计数复用 {@link TokenEstimator}（粗估，不引 tiktoken）。</p>
 */
@Slf4j
@Component
public class HeadingAwareChunkingStrategy implements ChunkingStrategy {

    /** 句子结束符（中英文） */
    private static final Set<Character> SENTENCE_END = Set.of('。', '！', '？', '；', '.', '!', '?', ';', '\n');

    @Override
    public List<Chunk> chunk(List<ParsedBlock> blocks, ChunkingOptions options) {
        if (blocks == null || blocks.isEmpty()) {
            return List.of();
        }
        List<Chunk> chunks = new ArrayList<>();
        int chunkIndex = 0;
        int cursor = 0;
        for (Section section : aggregate(blocks, options.titleAggregation())) {
            int baseOffset = cursor;
            cursor += section.text().length() + 1;
            chunkIndex = splitSection(section, baseOffset, options, chunks, chunkIndex);
        }
        List<Chunk> result = dropTinyChunks(chunks, options.minChunkSize());
        log.info("分段完成: 块数={}, chunkSize={}, overlap={}, 丢弃碎片={}",
                result.size(), options.chunkSize(), options.chunkOverlap(), chunks.size() - result.size());
        return result;
    }

    // ---------- 1. 标题聚合 ----------

    /** 按 titlePath 合并为语义段（保持出现顺序）；关闭标题聚合时整篇视为一段 */
    private List<Section> aggregate(List<ParsedBlock> blocks, boolean titleAggregation) {
        if (!titleAggregation) {
            StringBuilder all = new StringBuilder();
            for (ParsedBlock block : blocks) {
                all.append(block.text()).append('\n');
            }
            return List.of(new Section("", all.toString().strip()));
        }
        Map<String, StringBuilder> grouped = new LinkedHashMap<>();
        for (ParsedBlock block : blocks) {
            String key = block.titlePath() == null ? "" : block.titlePath();
            grouped.computeIfAbsent(key, k -> new StringBuilder()).append(block.text()).append('\n');
        }
        List<Section> sections = new ArrayList<>(grouped.size());
        for (Map.Entry<String, StringBuilder> entry : grouped.entrySet()) {
            String text = entry.getValue().toString().strip();
            if (StringUtils.hasText(text)) {
                sections.add(new Section(entry.getKey(), text));
            }
        }
        return sections;
    }

    // ---------- 2~4. 段内切分 + 重叠 ----------

    private int splitSection(Section section, int baseOffset, ChunkingOptions options,
                             List<Chunk> chunks, int chunkIndex) {
        String text = section.text();
        int totalTokens = TokenEstimator.estimate(text);
        if (totalTokens <= options.chunkSize()) {
            chunks.add(new Chunk(text, section.titlePath(), chunkIndex++, totalTokens, baseOffset));
            return chunkIndex;
        }

        List<Piece> pieces = buildPieces(text, baseOffset, options.chunkSize());
        int cursor = 0;
        while (cursor < pieces.size()) {
            int start = cursor;
            if (!chunks.isEmpty()) {
                start = rewindForOverlap(pieces, cursor, options.chunkOverlap());
            }
            int end = cursor;
            int tokens = 0;
            while (end < pieces.size()) {
                int pieceTokens = pieces.get(end).tokens();
                if (tokens > 0 && tokens + pieceTokens > options.chunkSize()) {
                    break;
                }
                tokens += pieceTokens;
                end++;
            }
            StringBuilder content = new StringBuilder();
            for (int i = start; i < end; i++) {
                if (!content.isEmpty()) {
                    content.append(' ');
                }
                content.append(pieces.get(i).text());
            }
            String chunkContent = content.toString();
            chunks.add(new Chunk(chunkContent, section.titlePath(), chunkIndex++,
                    TokenEstimator.estimate(chunkContent), pieces.get(start).offset()));
            cursor = end;
        }
        return chunkIndex;
    }

    /** 新块起点回带：向前取整句，累计 token 不超过 overlap（overlap=0 时不回带） */
    private int rewindForOverlap(List<Piece> pieces, int cursor, int overlap) {
        int start = cursor;
        int accumulated = 0;
        while (start > 0) {
            int pieceTokens = pieces.get(start - 1).tokens();
            if (accumulated + pieceTokens > overlap) {
                break;
            }
            accumulated += pieceTokens;
            start--;
        }
        return start;
    }

    /**
     * 段内切句；超长单句按「字符数 / token 数」比例硬切，保证每片不超过 chunkSize。
     *
     * @param baseOffset 段首在清洗后全文中的偏移，用于换算每个 piece 的绝对偏移
     */
    private List<Piece> buildPieces(String text, int baseOffset, int chunkSize) {
        List<Piece> pieces = new ArrayList<>();
        int searchFrom = 0;
        for (String sentence : splitSentences(text)) {
            int at = text.indexOf(sentence, searchFrom);
            if (at < 0) {
                at = searchFrom;
            }
            searchFrom = at + sentence.length();
            int tokens = TokenEstimator.estimate(sentence);
            if (tokens <= chunkSize) {
                pieces.add(new Piece(sentence, baseOffset + at, tokens));
                continue;
            }
            int charsPerPiece = Math.max(1, (int) ((long) sentence.length() * chunkSize / tokens));
            for (int offset = 0; offset < sentence.length(); offset += charsPerPiece) {
                String part = sentence.substring(offset, Math.min(sentence.length(), offset + charsPerPiece));
                pieces.add(new Piece(part, baseOffset + at + offset, TokenEstimator.estimate(part)));
            }
        }
        return pieces;
    }

    /** 切句：保留结束符；英文句点要求后接空白/结尾，避免切碎小数与网址 */
    private List<String> splitSentences(String text) {
        List<String> sentences = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            current.append(c);
            if (!SENTENCE_END.contains(c)) {
                continue;
            }
            if ((c == '.' || c == '!' || c == '?') && i + 1 < text.length()
                    && !Character.isWhitespace(text.charAt(i + 1))) {
                continue;
            }
            String sentence = current.toString().strip();
            if (!sentence.isEmpty()) {
                sentences.add(sentence);
            }
            current.setLength(0);
        }
        String tail = current.toString().strip();
        if (!tail.isEmpty()) {
            sentences.add(tail);
        }
        return sentences;
    }

    // ---------- 5. 去碎片 + 重排序号 ----------

    private List<Chunk> dropTinyChunks(List<Chunk> chunks, int minChunkSize) {
        if (chunks.size() <= 1) {
            return chunks;
        }
        List<Chunk> result = new ArrayList<>(chunks.size());
        for (Chunk chunk : chunks) {
            if (chunk.tokenCount() >= minChunkSize) {
                result.add(chunk);
            }
        }
        if (result.isEmpty()) {
            return chunks;
        }
        List<Chunk> reindexed = new ArrayList<>(result.size());
        for (int i = 0; i < result.size(); i++) {
            Chunk chunk = result.get(i);
            reindexed.add(new Chunk(chunk.content(), chunk.titlePath(), i, chunk.tokenCount(), chunk.charOffset()));
        }
        return reindexed;
    }

    /** 语义段（同一标题下的内容） */
    private record Section(String titlePath, String text) {
    }

    /** 切分最小单元（句子或超长句的片段） */
    private record Piece(String text, int offset, int tokens) {
    }
}
