package com.hify.knowledge.service;

/**
 * 切分参数（来自知识库配置，已 clamp 到合法区间）。
 *
 * @param chunkSize        目标块大小（token，200~1000）
 * @param chunkOverlap     相邻块重叠 token 数（0~300，且小于 chunkSize）
 * @param titleAggregation 是否按标题聚合（默认开）
 * @param minChunkSize     最小块 token 数，小于该值的碎片块丢弃（全篇仅一块时保留）
 */
public record ChunkingOptions(int chunkSize, int chunkOverlap, boolean titleAggregation, int minChunkSize) {

    /** 由知识库配置构造（做区间 clamp，越界静默收敛并由调用方记 warn 日志） */
    public static ChunkingOptions of(Integer chunkSize, Integer chunkOverlap) {
        int size = chunkSize == null ? 500 : Math.clamp(chunkSize, 200, 1000);
        int overlap = chunkOverlap == null ? 100 : Math.clamp(chunkOverlap, 0, 300);
        if (overlap >= size) {
            overlap = size / 5;
        }
        return new ChunkingOptions(size, overlap, true, 20);
    }
}
