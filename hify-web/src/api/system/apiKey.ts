import { get, post, put, del } from '@/utils/request'
import type { PageQuery, PageResult } from '@/types'

/** API Key 状态 */
export type ApiKeyStatus = 'ENABLED' | 'DISABLED'

export interface ApiKey {
  /** 雪花 ID（19 位），后端以字符串返回以避免 JS 精度丢失 */
  id: string
  /** 备注名 */
  name: string
  /** 归属应用 id（开放对话接口按此决定模型/提示词/知识库），可空 = 未绑定 */
  appId?: string
  /** 掩码展示（如 hify_ab12****wxyz），明文永不回显 */
  keyHint: string
  status: ApiKeyStatus
  /** 过期时间（无 = 永不过期） */
  expiresAt?: string
  /** 最近一次认证成功时间 */
  lastUsedAt?: string
  createTime: string
}

/** 创建出参：在 ApiKey 基础上额外携带一次明文 */
export interface ApiKeyCreated extends ApiKey {
  /** 完整明文 Key，仅此一次返回，丢失只能重建 */
  apiKey: string
}

/** 分页查询参数 */
export type ApiKeyQuery = PageQuery & {
  keyword?: string
  status?: ApiKeyStatus
}

/** 新增 / 编辑入参 */
export interface ApiKeyPayload {
  name: string
  appId?: string
  /** 过期时间（不传 = 永不过期；编辑时清空 = 清除过期） */
  expiresAt?: string
}

/** 分页查询 API Key */
export function getApiKeyPage(params: ApiKeyQuery): Promise<PageResult<ApiKey>> {
  return get<PageResult<ApiKey>>('/v1/system/api-keys', params)
}

/** 创建：响应含一次性明文，须立即保存 */
export function createApiKey(data: ApiKeyPayload): Promise<ApiKeyCreated> {
  return post<ApiKeyCreated>('/v1/system/api-keys', data)
}

/** 更新元信息（名称 / 归属 appId / 过期时间） */
export function updateApiKey(id: string, data: ApiKeyPayload): Promise<ApiKey> {
  return put<ApiKey>(`/v1/system/api-keys/${id}`, data)
}

/** 启用 / 停用（停用立即失效） */
export function changeApiKeyStatus(id: string, status: ApiKeyStatus): Promise<ApiKey> {
  return put<ApiKey>(`/v1/system/api-keys/${id}/status`, { status })
}

/** 删除（吊销） */
export function deleteApiKey(id: string): Promise<void> {
  return del<void>(`/v1/system/api-keys/${id}`)
}
