import { get, post, put, del } from '@/utils/request'
import type { PageQuery, PageResult } from '@/types'

/** 模型类型 */
export type ModelType = 'CHAT' | 'EMBEDDING'

/** 提供商状态 */
export type ProviderStatus = 'ENABLED' | 'DISABLED'

export interface Provider {
  /** 雪花 ID（19 位），后端以字符串返回以避免 JS 精度丢失 */
  id: string
  name: string
  /** 固定 OPENAI_COMPATIBLE */
  providerType: string
  baseUrl: string
  /** Key 掩码（****后 4 位），明文永不回显 */
  keyHint: string
  status: ProviderStatus
  /** 名下模型数量（后端 Long 以字符串返回） */
  modelCount: string
  createTime: string
}

export interface ProviderPayload {
  name: string
  /** 须含 /v1，如 https://api.deepseek.com/v1 */
  baseUrl: string
  /** 编辑时留空表示不修改 */
  apiKey?: string
}

/** 连通性测试结果 */
export interface ConnectionTestResult {
  success: boolean
  latencyMs: number
  errorCode: number | null
  errorMessage: string | null
  /** 实际探测方式描述（如「实测模型 doubao-embedding-vision（EMBEDDING），返回 2048 维」） */
  probeTarget: string | null
}

export interface LlmModel {
  id: string
  providerId: string
  name: string
  /** 实际调用名（如 deepseek-chat / text-embedding-v3） */
  modelName: string
  modelType: ModelType
  contextWindow?: number
  /** 输入单价（元/token） */
  inputUnitPrice: number
  /** 输出单价（元/token） */
  outputUnitPrice: number
  status: ProviderStatus
  createTime: string
}

export interface ModelPayload {
  name: string
  modelName: string
  modelType: ModelType
  contextWindow?: number
  inputUnitPrice: number
  outputUnitPrice: number
}

export type ProviderQuery = PageQuery & {
  keyword?: string
  status?: ProviderStatus
}

export type ModelQuery = PageQuery & {
  providerId: string
  keyword?: string
  modelType?: ModelType
  status?: ProviderStatus
}

/** 主流 OpenAI 兼容端点（添加提供商时参考） */
export const PROVIDER_PRESETS: { name: string; baseUrl: string }[] = [
  { name: 'DeepSeek', baseUrl: 'https://api.deepseek.com/v1' },
  { name: '阿里百炼（通义，兼容模式）', baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1' },
  { name: 'Moonshot Kimi', baseUrl: 'https://api.moonshot.cn/v1' },
]

export const MODEL_TYPE_LABEL: Record<ModelType, string> = {
  CHAT: '对话',
  EMBEDDING: '向量',
}

/** 分页查询提供商 */
export function getProviderPage(params: ProviderQuery): Promise<PageResult<Provider>> {
  return get<PageResult<Provider>>('/v1/llm/providers', params)
}

/** 创建提供商 */
export function createProvider(data: ProviderPayload): Promise<Provider> {
  return post<Provider>('/v1/llm/providers', data)
}

/** 更新提供商（apiKey 留空 = 不修改） */
export function updateProvider(id: string, data: ProviderPayload): Promise<Provider> {
  return put<Provider>(`/v1/llm/providers/${id}`, data)
}

/** 删除提供商（名下有模型时后端拒绝） */
export function deleteProvider(id: string): Promise<void> {
  return del<void>(`/v1/llm/providers/${id}`)
}

/** 连通性测试（实际调用上游 GET /models） */
export function testProviderConnection(id: string): Promise<ConnectionTestResult> {
  return post<ConnectionTestResult>(`/v1/llm/providers/${id}/test-connection`)
}

/** 分页查询模型（按提供商） */
export function getModelPage(params: ModelQuery): Promise<PageResult<LlmModel>> {
  return get<PageResult<LlmModel>>('/v1/llm/models', params)
}

/** 创建模型 */
export function createModel(providerId: string, data: ModelPayload): Promise<LlmModel> {
  return post<LlmModel>('/v1/llm/models', { providerId, ...data })
}

/** 更新模型 */
export function updateModel(id: string, data: ModelPayload): Promise<LlmModel> {
  return put<LlmModel>(`/v1/llm/models/${id}`, data)
}

/** 删除模型 */
export function deleteModel(id: string): Promise<void> {
  return del<void>(`/v1/llm/models/${id}`)
}
