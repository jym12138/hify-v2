import { get } from '@/utils/request'
import type { PageQuery, PageResult } from '@/types'
import type { LlmModel } from '@/api/llm/provider'

/** LLM 调用状态（与 llm_call_log.status 一致） */
export type CostCallStatus = 'SUCCESS' | 'FAILED' | 'TIMEOUT'

/** 未归属应用 / 未知模型的哨兵值：后端把 llm_call_log 里的 NULL 折成 0 */
export const UNSET_ID = '0'

/**
 * 总览。
 *
 * <p>token 合计与调用次数是 Long，后端序列化成字符串；金额是 BigDecimal，序列化成数字。</p>
 * <p>{@code callCount} 含 FAILED / TIMEOUT（失败的调用 token 与成本为 0），
 * 所以它不等于「成功调用次数」——聚合表没有 status 维度，做不出成功率。</p>
 */
export interface CostOverview {
  totalCost: number
  promptTokens: string
  completionTokens: string
  totalTokens: string
  callCount: string
  /** 区间内有调用的天数（不是区间长度） */
  activeDays: string
}

/** 每日趋势的一行（区间内无数据的日期由后端补 0） */
export interface CostTrend {
  statDate: string
  promptTokens: string
  completionTokens: string
  totalTokens: string
  totalCost: number
  callCount: string
}

/** 按应用聚合的一行 */
export interface CostAppStat {
  /** '0' 表示未归属（调用未绑定应用，如工作流试跑） */
  appId: string
  promptTokens: string
  completionTokens: string
  totalTokens: string
  totalCost: number
  callCount: string
}

/** 按模型聚合的一行 */
export interface CostModelStat {
  /** '0' 表示未知模型（源记录 model_id 为空） */
  modelId: string
  promptTokens: string
  completionTokens: string
  totalTokens: string
  totalCost: number
  callCount: string
}

/** 看板：四部分共享同一组筛选与时间窗口，所以合成一个接口 */
export interface CostDashboard {
  overview: CostOverview
  trend: CostTrend[]
  byApp: CostAppStat[]
  byModel: CostModelStat[]
}

/** 看板查询（时间范围必填，跨度上限 366 天） */
export interface CostDashboardQuery {
  startDate: string
  endDate: string
  appId?: string
  modelId?: string
}

/** 明细查询（时间范围必填，跨度上限 90 天；page * pageSize 上限 1000） */
export interface CostCallLogQuery extends PageQuery {
  startDate: string
  endDate: string
  appId?: string
  modelId?: string
  status?: CostCallStatus
}

/** LLM 调用明细一行 */
export interface CostCallLog {
  id: string
  /** 可空：调用未绑定应用时源记录就是 NULL */
  appId?: string | null
  modelId?: string | null
  modelName?: string | null
  promptTokens: string
  completionTokens: string
  totalTokens: string
  totalCost: number
  status: CostCallStatus
  errorMsg?: string | null
  latencyMs?: number | null
  traceId?: string | null
  createTime: string
}

export const CALL_STATUS_LABEL: Record<CostCallStatus, string> = {
  SUCCESS: '成功',
  FAILED: '失败',
  TIMEOUT: '超时',
}

export const CALL_STATUS_TAG: Record<CostCallStatus, 'success' | 'danger' | 'warning'> = {
  SUCCESS: 'success',
  FAILED: 'danger',
  TIMEOUT: 'warning',
}

/** 看板：总览 + 每日趋势 + 按应用/模型排行 */
export function getCostDashboard(params: CostDashboardQuery): Promise<CostDashboard> {
  return get<CostDashboard>('/v1/cost/dashboard', params)
}

/** LLM 调用明细（分页，必带时间范围） */
export function getCostCallLogPage(params: CostCallLogQuery): Promise<PageResult<CostCallLog>> {
  return get<PageResult<CostCallLog>>('/v1/cost/call-logs', params)
}

/**
 * 模型下拉 / 名字解析用。
 *
 * <p>刻意不用 {@code getChatModelOptions()}——它写死了 {@code modelType=CHAT & status=ENABLED}，
 * 会漏掉 EMBEDDING 与已停用的模型，导致成本明细里大片模型名解析不出来。
 * 这里不加任何过滤（后端 providerId 为空时不过滤），与 {@code getChatModelOptions} 同款写法。</p>
 */
export function getCostModelOptions(): Promise<PageResult<LlmModel>> {
  return get<PageResult<LlmModel>>('/v1/llm/models', { pageSize: 100 })
}
