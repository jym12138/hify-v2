package com.hify.knowledge.service;

/**
 * 文档异步处理（解析 → 清洗 → 分段 → 向量化 → 入库）。
 *
 * <p>必须是独立 bean：{@code @Async} 在同类自调用下不生效，上传/重试接口通过本接口调用。</p>
 */
public interface DocumentProcessService {

    /**
     * 异步处理文档（立即返回，状态流转见 kb_document.status）。
     *
     * <p>幂等：内部用条件更新（CAS）抢占 PROCESSING，重复触发只有一次真正执行。</p>
     */
    void processAsync(Long documentId);
}
