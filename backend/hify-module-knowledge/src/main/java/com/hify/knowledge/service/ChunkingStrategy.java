package com.hify.knowledge.service;

import java.util.List;

/**
 * 分段策略（tech-solutions §3.4：标题聚合 + 句子边界二次切分 + 重叠窗口）。
 */
public interface ChunkingStrategy {

    /**
     * 切分。
     *
     * @param blocks  解析后的块（已清洗）
     * @param options 切分参数（来自知识库配置）
     * @return 分段列表（chunkIndex 从 0 连续）
     */
    List<Chunk> chunk(List<ParsedBlock> blocks, ChunkingOptions options);
}
