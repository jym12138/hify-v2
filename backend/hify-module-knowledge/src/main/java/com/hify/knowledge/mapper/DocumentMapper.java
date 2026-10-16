package com.hify.knowledge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hify.knowledge.domain.Document;
import org.apache.ibatis.annotations.Param;

/**
 * 文档 Mapper。
 *
 * <p>状态流转用原生 SQL：{@link #markProcessing} 是<b>条件更新（CAS）</b>，
 * 并发触发同一文档解析时只有一个线程能抢到，天然幂等，无需分布式锁。</p>
 */
public interface DocumentMapper extends BaseMapper<Document> {

    /**
     * 抢占解析：PENDING / FAILED → PROCESSING。
     *
     * @return 影响行数；0 表示已被其它线程抢占或状态不允许（调用方直接放弃本次处理）
     */
    int markProcessing(@Param("id") Long id);

    /** 置为待解析（重新解析用，允许从 SUCCESS / FAILED 进入） */
    int markPending(@Param("id") Long id);

    /** 置为成功 */
    int markSuccess(@Param("id") Long id);

    /** 置为失败并记录原因 */
    int markFailed(@Param("id") Long id, @Param("errorMsg") String errorMsg);
}
