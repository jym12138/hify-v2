package com.hify.knowledge.service;

/**
 * 检索命中项（下一轮 chat 接入 RAG 时复用本结构落 chat_message_reference 快照）。
 *
 * @param segmentId    命中分段 id（kb_segment.id）
 * @param kbId         所属知识库
 * @param documentId   所属文档（kb_document.id）
 * @param documentName 文档名（引用展示）
 * @param chunkIndex   块序号
 * @param titlePath    标题路径（引用展示）
 * @param content      块内容（引用快照正文）
 * @param score        余弦相似度（1 - 距离，越大越相关）
 */
public record RetrievalHit(Long segmentId, Long kbId, Long documentId, String documentName,
                           Integer chunkIndex, String titlePath, String content, Double score) {
}
