import { get, post, put, del } from '@/utils/request'
import type { PageQuery, PageResult } from '@/types'

/** 应用状态 */
export type AppStatus = 'ENABLED' | 'DISABLED'

/** 应用类型：CHAT = 对话型（绑模型 + 知识库）；WORKFLOW = 工作流型（绑一个工作流定义） */
export type AppType = 'CHAT' | 'WORKFLOW'

/** 应用类型展示名 */
export const APP_TYPE_LABEL: Record<AppType, string> = {
  CHAT: '对话型',
  WORKFLOW: '工作流型',
}

/** 应用（列表 / 更新出参；不含 promptTemplate 大字段） */
export interface App {
  /** 雪花 ID（19 位），后端以字符串返回以避免 JS 精度丢失 */
  id: string
  /** 应用唯一编码（创建后不可改，开放接口路由用） */
  appCode: string
  name: string
  description?: string
  /** 应用类型（创建后不可改） */
  appType: AppType
  /** 绑定对话模型 id（字符串弱关联 llm_model.id；空 = 未配置） */
  modelId?: string
  /** 绑定模型展示名（模型被删后为空） */
  modelName?: string
  /** 绑定的知识库 id 数组（空 = 不启用 RAG） */
  kbIds?: string[]
  /** 绑定的工作流定义 id（仅 WORKFLOW 型有意义；空 = 未绑定） */
  wfDefinitionId?: string
  status: AppStatus
  createTime: string
  updateTime: string
}

/** 应用详情出参（编辑回显：在 App 基础上补充 promptTemplate） */
export interface AppDetail extends App {
  promptTemplate?: string
}

/** 分页查询参数 */
export type AppQuery = PageQuery & {
  keyword?: string
  status?: AppStatus
}

/** 新增入参 */
export interface AppCreatePayload {
  appCode: string
  name: string
  description?: string
  /** 应用类型（可空，缺省 CHAT；创建后不可改） */
  appType?: AppType
  /** 绑定对话模型 id（可空） */
  modelId?: string
  promptTemplate?: string
  /** 知识库模块落地前为弱关联，仅记录 id */
  kbIds?: string[]
  /** 绑定的工作流定义 id（仅 WORKFLOW 型有意义；弱关联，不校验存在性与发布状态） */
  wfDefinitionId?: string
}

/** 编辑入参（appCode 与 appType 不可改） */
export interface AppUpdatePayload {
  name: string
  description?: string
  modelId?: string
  promptTemplate?: string
  kbIds?: string[]
  /** 绑定的工作流定义 id（可空 = 解绑） */
  wfDefinitionId?: string
}

/** 对话模型下拉项（取自 llm 模块） */
export interface ChatModelOption {
  id: string
  name: string
  modelName: string
}

/** 分页查询应用 */
export function getAppPage(params: AppQuery): Promise<PageResult<App>> {
  return get<PageResult<App>>('/v1/system/apps', params)
}

/** 应用详情（含 promptTemplate，编辑回显用） */
export function getAppDetail(id: string): Promise<AppDetail> {
  return get<AppDetail>(`/v1/system/apps/${id}`)
}

/** 创建应用 */
export function createApp(data: AppCreatePayload): Promise<App> {
  return post<App>('/v1/system/apps', data)
}

/** 更新应用 */
export function updateApp(id: string, data: AppUpdatePayload): Promise<App> {
  return put<App>(`/v1/system/apps/${id}`, data)
}

/** 启用 / 停用 */
export function changeAppStatus(id: string, status: AppStatus): Promise<App> {
  return put<App>(`/v1/system/apps/${id}/status`, { status })
}

/** 删除应用（逻辑删） */
export function deleteApp(id: string): Promise<void> {
  return del<void>(`/v1/system/apps/${id}`)
}

/** 可绑定的对话模型下拉（启用中的 CHAT 模型） */
export function getChatModelOptions(): Promise<PageResult<ChatModelOption>> {
  return get<PageResult<ChatModelOption>>('/v1/llm/models', {
    modelType: 'CHAT',
    status: 'ENABLED',
    pageSize: 100,
  })
}
