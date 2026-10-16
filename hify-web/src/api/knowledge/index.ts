import { get, post, put, del, upload } from '@/utils/request'
import type { PageQuery, PageResult } from '@/types'

/**
 * 知识库（RAG）模块接口。
 *
 * 后端：hify-module-knowledge，路由前缀 /api/v1/knowledge。
 * 所有 id 为 19 位雪花 ID，后端统一以字符串返回（见 framework/JacksonConfig），前端一律按 string 处理。
 */

/** 知识库状态 */
export type KnowledgeBaseStatus = 'ENABLED' | 'DISABLED'

/** 文档解析状态（PENDING → PROCESSING → SUCCESS / FAILED） */
export type DocumentStatus = 'PENDING' | 'PROCESSING' | 'SUCCESS' | 'FAILED'

/** 支持的文件类型（与后端 FileTypeEnum 白名单一致） */
export type KnowledgeFileType = 'docx' | 'pdf' | 'md' | 'txt'

/** el-upload / input[type=file] 的 accept 值 */
export const KNOWLEDGE_ACCEPT = '.docx,.pdf,.md,.txt'

/** 单文件大小上限 MB（与后端 hify.knowledge.max-file-size 一致） */
export const KNOWLEDGE_MAX_FILE_MB = 20

/** 文档状态展示文案 */
export const DOCUMENT_STATUS_LABEL: Record<DocumentStatus, string> = {
  PENDING: '待处理',
  PROCESSING: '解析中',
  SUCCESS: '已完成',
  FAILED: '失败',
}

/** 文档状态标签样式 */
export const DOCUMENT_STATUS_TAG: Record<DocumentStatus, 'info' | 'primary' | 'success' | 'danger'> = {
  PENDING: 'info',
  PROCESSING: 'primary',
  SUCCESS: 'success',
  FAILED: 'danger',
}

/** 知识库（列表 / 详情出参） */
export interface KnowledgeBase {
  id: string
  name: string
  description?: string
  /** 绑定的向量化模型 id（llm_model.id，弱关联）；为空则无法上传与检索 */
  embeddingModelId?: string
  /** 分段长度（token 估算值），默认 500 */
  chunkSize: number
  /** 相邻分段重叠长度，默认 100 */
  chunkOverlap: number
  /** 检索默认 Top-K，默认 5 */
  topK: number
  /** 检索默认相似度阈值，默认 0.5 */
  threshold: number
  status: KnowledgeBaseStatus
  createTime: string
  updateTime: string
}

/** 知识库分页查询参数 */
export type KnowledgeBaseQuery = PageQuery & {
  keyword?: string
  status?: KnowledgeBaseStatus
}

/** 新建知识库入参 */
export interface KnowledgeBaseCreatePayload {
  name: string
  description?: string
  embeddingModelId: string
  chunkSize?: number
  chunkOverlap?: number
  topK?: number
  threshold?: number
}

/** 编辑知识库入参（后端为全量更新语义，字段需完整回传） */
export type KnowledgeBaseUpdatePayload = KnowledgeBaseCreatePayload

/** 知识库文档 */
export interface KnowledgeDocument {
  id: string
  kbId: string
  /** 原始文件名（存储层用生成的 uuid 落盘，此处仅作展示） */
  name: string
  fileType: KnowledgeFileType
  /** 字节数；后端 Long 统一序列化为字符串 */
  fileSize: string
  status: DocumentStatus
  /** 解析失败原因（status = FAILED 时有值） */
  errorMsg?: string
  /**
   * 已生成的分段数。后端 Long 序列化为字符串，前端判空/比较前需 Number() 转换
   * （"0" 是 truthy，直接用会误判为「有分段」）。
   */
  segmentCount?: string | number
  createTime: string
  updateTime: string
}

/** 文档分页查询参数 */
export type DocumentQuery = PageQuery & {
  kbId: string
  keyword?: string
  status?: DocumentStatus
}

/** 分段（列表项，content 为预览） */
export interface DocumentSegment {
  id: string
  documentId: string
  /** 段序号，从 0 开始 */
  chunkIndex: number
  /** 标题路径，如「产品使用手册 > 第一章 安装说明」 */
  titlePath?: string
  tokenCount?: number
  charOffset?: number
  contentPreview: string
  createTime: string
}

/** 分段详情（含完整内容与所属文档名） */
export interface DocumentSegmentDetail extends Omit<DocumentSegment, 'contentPreview'> {
  kbId: string
  documentName?: string
  content: string
}

/** 检索请求 */
export interface RetrievalPayload {
  query: string
  kbIds: string[]
  /** 缺省用知识库配置的 topK */
  topK?: number
  /** 缺省用知识库配置的 threshold */
  threshold?: number
  /** 同一文档最多保留几块（0 = 不去重），默认 2 */
  perDocumentLimit?: number
}

/** 检索命中（score 为余弦相似度，越大越相关） */
export interface RetrievalHit {
  segmentId: string
  kbId: string
  documentId: string
  documentName?: string
  chunkIndex: number
  titlePath?: string
  content: string
  score: number
}

/** 向量化模型下拉项（取自 llm 模块启用中的 EMBEDDING 模型） */
export interface EmbeddingModelOption {
  id: string
  name: string
  modelName: string
}

// ---------------- 知识库 ----------------

/** 分页查询知识库 */
export function getKnowledgeBasePage(params: KnowledgeBaseQuery): Promise<PageResult<KnowledgeBase>> {
  return get<PageResult<KnowledgeBase>>('/v1/knowledge/bases', params)
}

/** 知识库详情 */
export function getKnowledgeBaseDetail(id: string): Promise<KnowledgeBase> {
  return get<KnowledgeBase>(`/v1/knowledge/bases/${id}`)
}

/** 新建知识库 */
export function createKnowledgeBase(data: KnowledgeBaseCreatePayload): Promise<KnowledgeBase> {
  return post<KnowledgeBase>('/v1/knowledge/bases', data)
}

/** 更新知识库（全量语义；换 embeddingModelId 后需重新解析文档才会按新模型向量化） */
export function updateKnowledgeBase(id: string, data: KnowledgeBaseUpdatePayload): Promise<KnowledgeBase> {
  return put<KnowledgeBase>(`/v1/knowledge/bases/${id}`, data)
}

/** 删除知识库（逻辑删库 + 物理删分段；磁盘文件保留） */
export function deleteKnowledgeBase(id: string): Promise<void> {
  return del<void>(`/v1/knowledge/bases/${id}`)
}

// ---------------- 文档 ----------------

/** 分页查询文档 */
export function getDocumentPage(params: DocumentQuery): Promise<PageResult<KnowledgeDocument>> {
  return get<PageResult<KnowledgeDocument>>('/v1/knowledge/documents', params)
}

/** 文档详情 */
export function getDocumentDetail(id: string): Promise<KnowledgeDocument> {
  return get<KnowledgeDocument>(`/v1/knowledge/documents/${id}`)
}

/**
 * 上传文档（multipart）。落库后由后端异步解析 + 向量化，返回时状态为 PENDING，
 * 调用方需轮询列表直到不再是 PENDING / PROCESSING。
 */
export function uploadDocument(
  kbId: string,
  file: File,
  onProgress?: (percent: number) => void,
): Promise<KnowledgeDocument> {
  const formData = new FormData()
  formData.append('kbId', kbId)
  formData.append('file', file)
  return upload<KnowledgeDocument>('/v1/knowledge/documents/upload', formData, onProgress)
}

/** 删除文档（逻辑删文档 + 物理删分段 + 删磁盘文件） */
export function deleteDocument(id: string): Promise<void> {
  return del<void>(`/v1/knowledge/documents/${id}`)
}

/** 重新解析（清空旧分段后重跑解析与向量化） */
export function reparseDocument(id: string): Promise<void> {
  return post<void>(`/v1/knowledge/documents/${id}/reparse`)
}

// ---------------- 分段 ----------------

/** 分页查询某文档的分段（不含向量） */
export function getSegmentPage(params: {
  documentId: string
  page: number
  pageSize: number
}): Promise<PageResult<DocumentSegment>> {
  return get<PageResult<DocumentSegment>>('/v1/knowledge/segments', params)
}

/** 分段详情（含完整内容） */
export function getSegmentDetail(id: string): Promise<DocumentSegmentDetail> {
  return get<DocumentSegmentDetail>(`/v1/knowledge/segments/${id}`)
}

// ---------------- 检索 ----------------

/** 向量检索（返回空数组表示无命中或全被阈值过滤，不是错误） */
export function searchKnowledge(data: RetrievalPayload): Promise<RetrievalHit[]> {
  return post<RetrievalHit[]>('/v1/knowledge/retrieval/search', data)
}

// ---------------- 跨模块下拉 ----------------

/** 可选的向量化模型下拉（启用中的 EMBEDDING 模型） */
export function getEmbeddingModelOptions(): Promise<PageResult<EmbeddingModelOption>> {
  return get<PageResult<EmbeddingModelOption>>('/v1/llm/models', {
    modelType: 'EMBEDDING',
    status: 'ENABLED',
    pageSize: 100,
  })
}
