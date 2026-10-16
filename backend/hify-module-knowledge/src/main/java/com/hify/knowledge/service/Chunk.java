package com.hify.knowledge.service;

/**
 * 切分结果（待向量化入库的分段）。
 *
 * @param content    分段文本（含重叠窗口前缀）
 * @param titlePath  标题路径（引用溯源展示）
 * @param chunkIndex 块序号（0 起，连续）
 * @param tokenCount token 数（TokenEstimator 粗估）
 * @param charOffset 块首字符在「清洗后全文」中的偏移
 */
public record Chunk(String content, String titlePath, int chunkIndex, int tokenCount, int charOffset) {
}
