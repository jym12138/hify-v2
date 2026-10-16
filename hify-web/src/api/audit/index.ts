import { get } from '@/utils/request'
import type { PageQuery, PageResult } from '@/types'

/** 操作日志 */
export interface OperationLog {
  id: string
  userId: string | null
  username: string | null
  module: string | null
  action: string | null
  method: string | null
  path: string | null
  /** 请求参数（后端已脱敏，JSON 字符串） */
  params: string | null
  /** 结果摘要（失败为异常消息） */
  result: string | null
  status: string
  ip: string | null
  userAgent: string | null
  latencyMs: number | null
  traceId: string | null
  createTime: string
}

/** 登录日志 */
export interface LoginLog {
  id: string
  userId: string | null
  username: string | null
  loginType: string
  status: string
  ip: string | null
  userAgent: string | null
  message: string | null
  createTime: string
}

/** 状态标签类型 */
export const STATUS_TAG: Record<string, 'success' | 'danger'> = {
  SUCCESS: 'success',
  FAILED: 'danger',
}

/** 状态中文 */
export const STATUS_LABEL: Record<string, string> = {
  SUCCESS: '成功',
  FAILED: '失败',
}

/** 审计模块选项（与后端 @Log value 的 module 前缀一致） */
export const MODULE_LABEL: Record<string, string> = {
  system: '用户',
  auth: '认证',
  user: '用户',
  apiKey: 'API Key',
  app: '应用',
  llm: '模型接入',
  knowledge: '知识库',
  workflow: '工作流',
  audit: '审计',
}

export interface OperationLogQuery extends PageQuery {
  startDate?: string
  endDate?: string
  userId?: string
  module?: string
  status?: string
}

export interface LoginLogQuery extends PageQuery {
  startDate?: string
  endDate?: string
  username?: string
  status?: string
}

/** 操作日志分页（时间范围必填，后端 8003 强校验） */
export function getOperationLogPage(params: OperationLogQuery): Promise<PageResult<OperationLog>> {
  return get<PageResult<OperationLog>>('/v1/audit/operation-logs', params)
}

/** 登录日志分页（时间范围必填） */
export function getLoginLogPage(params: LoginLogQuery): Promise<PageResult<LoginLog>> {
  return get<PageResult<LoginLog>>('/v1/audit/login-logs', params)
}
