package com.hify.cost.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.hify.cost.domain.CostUsageStat;
import com.hify.cost.dto.response.CostCallLogVO;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * cost 对 llm 模块 {@code llm_call_log} 的<b>全部</b>读取入口（只读）。
 *
 * <p><b>刻意不继承 {@code BaseMapper}</b>：继承会凭空给 cost 一个
 * {@code insert / updateById / deleteById} on {@code llm_call_log} 的写句柄，
 * 而 cost 对这张表只该有读能力（CLAUDE.md「消除环」约定：cost → llm 单向只读）。</p>
 *
 * <p><b>为什么不用 llm 的 {@code LlmCallLogMapper}</b>：code-organization §3.1 只允许跨模块
 * import 目标模块的 {@code service} 接口与 {@code dto}，禁止 import 其 {@code mapper} / {@code domain}。
 * 而 cost 本来就必须按列名读 {@code llm_call_log} 才能做聚合，所以把全部读 SQL 收在本模块的 XML 里，
 * 比「聚合裸读表、明细却绕一层 service」更一致，也让 cost 在 Java 层面零依赖 llm
 * （pom 里的 {@code cost → llm} 保留，它表达的是架构上的依赖方向）。</p>
 */
public interface CostCallLogMapper {

    /**
     * 按「日期 + 应用 + 模型」归并区间内的调用日志。
     *
     * <p>区间是<b>半开</b>的 {@code [from, to)}，调用方传 {@code endDate + 1 天的 0 点}。
     * WHERE 用范围而不是 {@code DATE(create_time) = ?}：后者对索引列套函数，会让
     * {@code idx_llm_call_log_create_time} 失效（db-standards §2.6）。</p>
     *
     * @param from 区间起点（含）
     * @param to   区间终点（不含）
     * @return 归并行；{@code id / createTime / updateTime} 为空，由调用方补齐
     */
    List<CostUsageStat> aggregateByDateAppModel(@Param("from") LocalDateTime from,
                                                @Param("to") LocalDateTime to);

    /** 源表最早的调用日期；表为空时返回 null（首次运行据此决定全量回填起点） */
    LocalDate selectEarliestDate();

    /**
     * 调用明细分页（时间范围必填，由 service 校验后传入）。
     *
     * <p>用 MyBatis-Plus 的 {@link IPage} 作为入参，由分页插件统一追加 LIMIT/OFFSET 与 COUNT
     * （插件已配 {@code DbType.POSTGRE_SQL}，单页上限 100）。</p>
     *
     * <p>排序固定 {@code create_time DESC, id DESC}：只按时间排会在同一毫秒的记录上抖动，
     * 分页结果不稳定（db-standards §4.4）。</p>
     */
    IPage<CostCallLogVO> selectCallLogPage(IPage<CostCallLogVO> page,
                                           @Param("startTime") LocalDateTime startTime,
                                           @Param("endTime") LocalDateTime endTime,
                                           @Param("appId") Long appId,
                                           @Param("modelId") Long modelId,
                                           @Param("status") String status);
}
