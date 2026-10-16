import { get, post, del } from '@/utils/request'
import type { PageQuery, PageResult } from '@/types'

/** 会话出参 */
export interface Conversation {
  /** 雪花 ID（19 位），后端以字符串返回以避免 JS 精度丢失 */
  id: string
  appId: string
  title: string
  createTime: string
  updateTime: string
}

/** 消息引用（RAG 引用溯源快照；回答正文里的 [n] 按 refIndex 匹配本列表） */
export interface ChatMessageReference {
  /** 引用编号 [n]，与回答正文中的编号一致 */
  refIndex: number
  segmentId: string
  kbId?: string
  documentId: string
  /** 文档名（快照） */
  documentName: string
  /** 标题路径（快照），可能为空 */
  titlePath?: string
  chunkIndex?: number
  /** 检索相似度（1 - 余弦距离，越大越相关） */
  score?: number
  /** 块正文（快照） */
  content?: string
}

/** 消息出参 */
export interface ChatMessage {
  id: string
  conversationId: string
  /** user / assistant（历史不含 system） */
  role: 'user' | 'assistant' | string
  content: string
  /** 提示 token 数（assistant 消息有值） */
  promptTokens?: string
  /** 补全 token 数（assistant 消息有值） */
  completionTokens?: string
  /** 引用溯源列表（走 RAG 的 assistant 消息有值，按 refIndex 升序） */
  references?: ChatMessageReference[]
  /** 工作流型应用的回答对应的运行实例 id（据此打开「运行详情」抽屉；对话型为 null） */
  wfInstanceId?: string
  createTime: string
}

/** 引用事件载荷（SSE reference 帧；sources 不含块正文，展开时取消息快照） */
export interface ChatReferenceSource {
  /** 引用编号，与 prompt 中的 [n] 一致 */
  index: number
  segmentId: string
  kbId?: string
  documentId?: string
  documentName?: string
  titlePath?: string
  chunkIndex?: number
  score?: number
}

/** reference 帧载荷：检索失败降级时带 degraded + reason */
export interface ChatReferencePayload {
  sources: ChatReferenceSource[]
  degraded?: boolean
  reason?: string
}

/** 流式对话入参（SSE 接口 /v1/chat/stream） */
export interface ChatStreamPayload {
  appId: string
  /** 可空：服务端按首条消息自动创建会话 */
  conversationId?: string
  message: string
}

/** 会话分页 */
export function getConversationPage(params: PageQuery & { appId: string }): Promise<PageResult<Conversation>> {
  return get<PageResult<Conversation>>('/v1/chat/conversations', params)
}

/** 新建空会话 */
export function createConversation(appId: string): Promise<Conversation> {
  return post<Conversation>(`/v1/chat/conversations?appId=${encodeURIComponent(appId)}`)
}

/** 删除会话 */
export function deleteConversation(id: string): Promise<void> {
  return del<void>(`/v1/chat/conversations/${id}`)
}

/** 消息分页（时间正序） */
export function getMessagePage(conversationId: string, page = 1, pageSize = 100): Promise<PageResult<ChatMessage>> {
  return get<PageResult<ChatMessage>>(`/v1/chat/conversations/${conversationId}/messages`, { page, pageSize })
}
