import { get, post, put, del } from '@/utils/request'
import type { PageQuery, PageResult } from '@/types'

/** 传输方式：只支持远程 HTTP，不支持 stdio */
export type McpTransport = 'STREAMABLE_HTTP' | 'HTTP_SSE'

/** 认证方式：本期只支持固定请求头 */
export type McpAuthType = 'NONE' | 'HEADER'

export type McpStatus = 'ENABLED' | 'DISABLED'

export interface McpServer {
  /** 雪花 ID（19 位），后端以字符串返回以避免 JS 精度丢失 */
  id: string
  name: string
  description?: string
  endpointUrl: string
  transport: McpTransport
  protocolVersion: string
  authType: McpAuthType
  authHeaderName?: string
  /** 只回「有没有配」，值（明文或密文）永不回显 */
  hasAuth: boolean
  status: McpStatus
  lastSyncTime?: string
  lastSyncStatus?: 'SUCCESS' | 'FAILED'
  lastSyncError?: string
  /** 已缓存工具总数（后端 Long 以字符串返回） */
  toolCount: string
  /** 其中启用中的工具数 */
  enabledToolCount: string
  createTime: string
}

export interface McpServerPayload {
  name: string
  description?: string
  endpointUrl: string
  transport: McpTransport
  protocolVersion?: string
  authType: McpAuthType
  authHeaderName?: string
  /** 编辑时留空 = 不修改（后端从不回传该值，所以编辑表单里这个框永远是空的） */
  authHeaderValue?: string
  status: McpStatus
}

/** 试连入参：带 id 且 authHeaderValue 留空时，后端复用该服务器已存的认证值 */
export interface McpTestPayload {
  id?: string
  endpointUrl: string
  transport: McpTransport
  protocolVersion?: string
  authType: McpAuthType
  authHeaderName?: string
  authHeaderValue?: string
}

export interface McpTestResult {
  success: boolean
  latencyMs: number
  errorCode: number | null
  errorMessage: string | null
  serverName: string | null
  serverVersion: string | null
  protocolVersion: string | null
  toolCount: number | null
}

export interface McpSyncResult {
  success: boolean
  added: number
  updated: number
  removed: number
  total: number
  errorCode: number | null
  errorMessage: string | null
}

export interface McpTool {
  /** 工具行 id（用于启停接口） */
  id: string
  serverId: string
  /** 工具名，调用时用它 */
  toolName: string
  title?: string
  description?: string
  /** 入参 JSON Schema，参数表单按它渲染 */
  inputSchema?: Record<string, any>
  outputSchema?: Record<string, any>
  status: McpStatus
  syncTime?: string
}

export type McpServerQuery = PageQuery & {
  keyword?: string
  status?: McpStatus
}

export const MCP_TRANSPORT_LABEL: Record<McpTransport, string> = {
  STREAMABLE_HTTP: 'Streamable HTTP',
  HTTP_SSE: 'HTTP + SSE（老版）',
}

/** 分页查询 MCP 服务器 */
export function getMcpServerPage(params: McpServerQuery): Promise<PageResult<McpServer>> {
  return get<PageResult<McpServer>>('/v1/mcp/servers', params)
}

/** 创建 MCP 服务器 */
export function createMcpServer(data: McpServerPayload): Promise<McpServer> {
  return post<McpServer>('/v1/mcp/servers', data)
}

/** 更新 MCP 服务器（authHeaderValue 留空 = 不修改） */
export function updateMcpServer(id: string, data: McpServerPayload): Promise<McpServer> {
  return put<McpServer>(`/v1/mcp/servers/${id}`, data)
}

/** 删除 MCP 服务器（连带删除其工具清单缓存） */
export function deleteMcpServer(id: string): Promise<void> {
  return del<void>(`/v1/mcp/servers/${id}`)
}

/** 试连未保存的配置 */
export function testMcpServerConfig(data: McpTestPayload): Promise<McpTestResult> {
  return post<McpTestResult>('/v1/mcp/servers/test', data)
}

/** 试连已保存的服务器 */
export function testMcpServer(id: string): Promise<McpTestResult> {
  return post<McpTestResult>(`/v1/mcp/servers/${id}/test`)
}

/** 从服务器拉取工具清单并落库 */
export function syncMcpTools(id: string): Promise<McpSyncResult> {
  return post<McpSyncResult>(`/v1/mcp/servers/${id}/sync`)
}

/** 查已缓存的工具清单（不打网络） */
export function getMcpTools(serverId: string): Promise<McpTool[]> {
  return get<McpTool[]>(`/v1/mcp/servers/${serverId}/tools`)
}

/** 单独启停一个工具 */
export function changeMcpToolStatus(id: string, status: McpStatus): Promise<McpTool> {
  return put<McpTool>(`/v1/mcp/tools/${id}/status`, { status })
}

/**
 * 取某服务器下<b>启用中</b>的工具，供工作流 MCP 节点下拉使用。
 *
 * <p>过滤放在前端做：管理页需要看到被屏蔽的工具（要能重新打开），画布只需要能选的。</p>
 */
export async function getEnabledMcpTools(serverId: string): Promise<McpTool[]> {
  const tools = await getMcpTools(serverId)
  return tools.filter((t) => t.status === 'ENABLED')
}

/** 工作流画布用的服务器下拉项 */
export interface McpServerOption {
  id: string
  name: string
  status: McpStatus
}

/**
 * 取启用中的服务器列表，供工作流 MCP 节点下拉使用。
 *
 * <p>pageSize=100 是分页插件上限；内部工具服务器数量不会接近这个量级。</p>
 */
export async function getMcpServerOptions(): Promise<McpServerOption[]> {
  const res = await getMcpServerPage({ page: 1, pageSize: 100 })
  return (res.list ?? []).map((s) => ({ id: s.id, name: s.name, status: s.status }))
}
