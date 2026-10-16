import { get, post, put, del } from '@/utils/request'
import type { PageQuery, PageResult } from '@/types'

/**
 * 工作流接口层。
 *
 * <p>对应后端 hify-module-workflow 的接口：定义 CRUD + 实例/节点执行只读查询 + 运行（触发 + SSE 事件流）。</p>
 *
 * <p>约定：后端 Long 统一序列化为字符串（防雪花 ID 丢精度），所以 id / appId / createBy
 * 这类字段前端一律当 string 处理。</p>
 */

/** 定义状态：草稿 / 已发布 */
export type WorkflowDefinitionStatus = 'DRAFT' | 'PUBLISHED'

/** 实例状态：运行中 / 成功 / 失败 / 已取消（用户主动停止） */
export type WorkflowInstanceStatus = 'RUNNING' | 'SUCCESS' | 'FAILED' | 'CANCELLED'

/** 节点执行状态：运行中 / 成功 / 失败 / 已跳过 / 已取消 */
export type WorkflowNodeExecStatus = 'RUNNING' | 'SUCCESS' | 'FAILED' | 'SKIPPED' | 'CANCELLED'

/** 支持的 9 种节点类型（与 tech-solutions §2.3 对齐，后端为不透明透传） */
export type WorkflowNodeType =
  | 'start'
  | 'end'
  | 'llm'
  | 'knowledge_retrieval'
  | 'branch'
  | 'aggregate'
  | 'http'
  | 'code'
  | 'mcp'

/** 条件分支的一条分支：expression 为 default 时是兜底分支 */
export interface WorkflowBranchCase {
  label: string
  expression: string
}

/**
 * 节点配置。按节点类型取用其中若干字段：
 * start/end 无配置；llm 用 modelId+prompt；knowledge_retrieval 用 kbIds+query+topK+threshold；
 * branch 用 cases；aggregate 用 template；http 用 method+url+headers+body；code 用 expression；
 * mcp 用 serverId+toolName+arguments。
 */
export interface WorkflowNodeConfig {
  modelId?: string
  prompt?: string
  kbIds?: string[]
  query?: string
  topK?: number
  threshold?: number
  cases?: WorkflowBranchCase[]
  template?: string
  method?: string
  url?: string
  headers?: Record<string, string>
  body?: string
  expression?: string
  /** MCP 节点：服务器 id（Long 以字符串传输） */
  serverId?: string
  /** MCP 节点：工具名（服务器上的唯一标识） */
  toolName?: string
  /**
   * MCP 节点：工具入参。各值可写 `{{ }}` 表达式——引擎的变量解析会递归下钻 Map，
   * 所以对象里每个值都会被解析（整串是一个表达式时还会保留原始类型）。
   */
  arguments?: Record<string, unknown>
}

/**
 * 节点文字。写入时可以是字符串，但 LogicFlow 的 getGraphData() 回读出来是
 * `{x, y, value}` 结构，所以两边都要能接（用 nodeTextOf 归一化后使用）。
 */
export type WorkflowNodeText = string | { x: number; y: number; value: string }

/** 画布节点（LogicFlow 数据形状：自定义数据放 properties） */
export interface WorkflowGraphNode {
  id: string
  type: WorkflowNodeType
  x: number
  y: number
  /** 节点上显示的文字 */
  text?: WorkflowNodeText
  properties?: WorkflowNodeProperties
}

export interface WorkflowNodeProperties {
  config?: WorkflowNodeConfig
  [key: string]: unknown
}

/** 画布连线 */
export interface WorkflowGraphEdge {
  id: string
  type?: string
  sourceNodeId: string
  targetNodeId: string
  /** 从源节点的哪个锚点连出（分支节点按 case 序号区分，形如 branch_1-out-0） */
  sourceAnchorId?: string
  targetAnchorId?: string
  /** 连线上的文字（分支连线自动标注 case 名） */
  text?: string
  properties?: Record<string, unknown>
}

/** 画布 JSON：后端只校验 nodes / edges 均为数组，不校验节点语义 */
export interface WorkflowGraph {
  nodes: WorkflowGraphNode[]
  edges: WorkflowGraphEdge[]
}

// ---------------- 定义 ----------------

/** 定义（列表出参，不含 graphJson 大字段） */
export interface WorkflowDefinition {
  id: string
  /** 归属应用 id（弱关联 sys_app，后端不校验存在性） */
  appId: string
  name: string
  /** 画布修订号：新建为 1，画布内容变更才 +1（只改名不涨） */
  version: number
  status: WorkflowDefinitionStatus
  createBy?: string
  createTime?: string
  updateTime?: string
}

/** 定义详情（含画布 JSON） */
export interface WorkflowDefinitionDetail extends WorkflowDefinition {
  graphJson?: WorkflowGraph | null
  updateBy?: string
}

export interface WorkflowDefinitionQuery extends PageQuery {
  appId?: string
  keyword?: string
  status?: WorkflowDefinitionStatus | ''
}

export interface WorkflowDefinitionCreatePayload {
  appId: string
  name: string
  /** 不传时后端落一份空画布 {nodes: [], edges: []} */
  graphJson?: WorkflowGraph
}

/** 更新入参：name 全量覆盖；graphJson / status 不传 = 保持原值 */
export interface WorkflowDefinitionUpdatePayload {
  name: string
  graphJson?: WorkflowGraph
  status?: WorkflowDefinitionStatus
}

// ---------------- 实例 / 节点执行 ----------------

/** 运行实例（列表出参，不含 input/output 大字段） */
export interface WorkflowInstance {
  id: string
  definitionId: string
  status: WorkflowInstanceStatus
  errorMsg?: string
  startTime?: string
  endTime?: string
  createBy?: string
  createTime?: string
  updateTime?: string
}

/** 运行实例详情（含本次运行的输入/输出） */
export interface WorkflowInstanceDetail extends WorkflowInstance {
  inputJson?: unknown
  outputJson?: unknown
}

export interface WorkflowInstanceQuery extends PageQuery {
  definitionId?: string
  status?: WorkflowInstanceStatus | ''
}

/** 单节点执行记录（列表出参，不含输入/输出） */
export interface WorkflowNodeExec {
  id: string
  instanceId: string
  /** 节点 id，与画布上的节点 id 对应 */
  nodeId: string
  nodeType: string
  status: WorkflowNodeExecStatus
  errorMsg?: string
  startTime?: string
  endTime?: string
  createTime?: string
}

/** 单节点执行详情（含该节点入参/出参，排查执行现场用） */
export interface WorkflowNodeExecDetail extends WorkflowNodeExec {
  inputJson?: unknown
  outputJson?: unknown
}

// ---------------- 运行事件（SSE 载荷） ----------------

/** 画布上单个节点的实时状态（snapshot 里带 startTime/endTime，增量事件只带 endTime） */
export interface WorkflowNodeState {
  nodeId: string
  nodeType: string
  status: WorkflowNodeExecStatus
  errorMsg?: string | null
  startTime?: string | null
  endTime?: string | null
}

/** SSE snapshot：订阅那一刻的全量状态，画布与日志区用它初始化 */
export interface WorkflowSnapshot {
  instanceId: string
  definitionId: string
  status: WorkflowInstanceStatus
  input?: unknown
  output?: unknown
  errorMsg?: string | null
  startTime?: string | null
  endTime?: string | null
  /** 只含已有执行记录的节点 */
  nodes: WorkflowNodeState[]
}

/** SSE node_started / node_finished：画布按它逐节点染色 */
export interface WorkflowNodeEvent {
  instanceId: string
  nodeId: string
  nodeType: string
  status: WorkflowNodeExecStatus
  output?: unknown
  errorMsg?: string | null
  endTime?: string | null
}

/** SSE instance_finished：整次运行的终态 */
export interface WorkflowInstanceEvent {
  instanceId: string
  status: WorkflowInstanceStatus
  output?: unknown
  errorMsg?: string | null
  endTime?: string | null
}

// ---------------- 展示用映射 ----------------

export const DEFINITION_STATUS_LABEL: Record<WorkflowDefinitionStatus, string> = {
  DRAFT: '草稿',
  PUBLISHED: '已发布',
}

export const DEFINITION_STATUS_TAG: Record<WorkflowDefinitionStatus, 'info' | 'success'> = {
  DRAFT: 'info',
  PUBLISHED: 'success',
}

export const INSTANCE_STATUS_LABEL: Record<WorkflowInstanceStatus, string> = {
  RUNNING: '运行中',
  SUCCESS: '成功',
  FAILED: '失败',
  CANCELLED: '已取消',
}

export const INSTANCE_STATUS_TAG: Record<
  WorkflowInstanceStatus,
  'warning' | 'success' | 'danger' | 'info'
> = {
  RUNNING: 'warning',
  SUCCESS: 'success',
  FAILED: 'danger',
  CANCELLED: 'info',
}

export const NODE_EXEC_STATUS_LABEL: Record<WorkflowNodeExecStatus, string> = {
  RUNNING: '运行中',
  SUCCESS: '成功',
  FAILED: '失败',
  SKIPPED: '已跳过',
  CANCELLED: '已取消',
}

export const NODE_EXEC_STATUS_TAG: Record<
  WorkflowNodeExecStatus,
  'warning' | 'success' | 'danger' | 'info'
> = {
  RUNNING: 'warning',
  SUCCESS: 'success',
  FAILED: 'danger',
  SKIPPED: 'info',
  CANCELLED: 'info',
}

// ---------------- 接口 ----------------

/** 定义分页（可按应用 / 名称关键字 / 状态过滤） */
export function getWorkflowDefinitionPage(
  params: WorkflowDefinitionQuery,
): Promise<PageResult<WorkflowDefinition>> {
  return get<PageResult<WorkflowDefinition>>('/v1/workflow/definitions', params)
}

/** 定义详情（含画布 JSON，画布页初始化用） */
export function getWorkflowDefinitionDetail(id: string): Promise<WorkflowDefinitionDetail> {
  return get<WorkflowDefinitionDetail>(`/v1/workflow/definitions/${id}`)
}

/** 新建定义（不传 graphJson 时后端落空画布） */
export function createWorkflowDefinition(
  data: WorkflowDefinitionCreatePayload,
): Promise<WorkflowDefinitionDetail> {
  return post<WorkflowDefinitionDetail>('/v1/workflow/definitions', data)
}

/** 更新定义（改名 / 存画布 / 发布状态都走这个接口） */
export function updateWorkflowDefinition(
  id: string,
  data: WorkflowDefinitionUpdatePayload,
): Promise<WorkflowDefinitionDetail> {
  return put<WorkflowDefinitionDetail>(`/v1/workflow/definitions/${id}`, data)
}

/** 删除定义（逻辑删，其下运行实例一并逻辑删） */
export function deleteWorkflowDefinition(id: string): Promise<void> {
  return del<void>(`/v1/workflow/definitions/${id}`)
}

/** 运行实例分页 */
export function getWorkflowInstancePage(
  params: WorkflowInstanceQuery,
): Promise<PageResult<WorkflowInstance>> {
  return get<PageResult<WorkflowInstance>>('/v1/workflow/instances', params)
}

/** 运行实例详情（含本次运行的输入/输出） */
export function getWorkflowInstanceDetail(id: string): Promise<WorkflowInstanceDetail> {
  return get<WorkflowInstanceDetail>(`/v1/workflow/instances/${id}`)
}

/** 某次运行下各节点的执行记录（不含节点输入/输出，展开单节点走 node-execs 详情） */
export function getInstanceNodes(instanceId: string): Promise<WorkflowNodeExec[]> {
  return get<WorkflowNodeExec[]>(`/v1/workflow/instances/${instanceId}/nodes`)
}

/** 单节点执行详情（含节点入参/出参） */
export function getNodeExecDetail(id: string): Promise<WorkflowNodeExecDetail> {
  return get<WorkflowNodeExecDetail>(`/v1/workflow/node-execs/${id}`)
}

// ---------------- 运行 ----------------

/**
 * 触发一次运行，返回运行实例 id。
 *
 * <p><b>不等执行完成</b>：后端立刻返回实例 id，执行在后台跑；拿 id 去
 * {@link workflowEventsUrl} 订阅事件流看实时进度。</p>
 *
 * <p>草稿（DRAFT）也能跑，不要求先发布。画布有问题时后端在建实例之前就报错，
 * 不会留下一条永远「运行中」的脏实例。</p>
 *
 * @param inputs 运行入参（自由 JSON，会被 start 节点原样输出；不传等价于空对象）
 */
export function runWorkflow(definitionId: string, inputs?: Record<string, unknown>): Promise<string> {
  return post<string>(`/v1/workflow/definitions/${definitionId}/run`, { inputs: inputs ?? {} })
}

/**
 * 主动停止一次运行。
 *
 * <p>同步返回只代表「停止请求已受理」：后端<b>不打断在途节点</b>（阻塞中的 LLM 调用没法安全中断），
 * 它们跑完后实例才置 CANCELLED 并推 {@code instance_finished}。所以停止后不要立刻断言状态，
 * 以事件流或重新查询为准。</p>
 *
 * <p>幂等：实例已是终态（点两次、或点的时候刚好跑完）后端也返回成功。</p>
 */
export function cancelWorkflowInstance(instanceId: string): Promise<void> {
  return post<void>(`/v1/workflow/instances/${instanceId}/cancel`)
}

/** 运行事件流的相对地址（配 getSse 用；sa-token 走请求头，不能用 EventSource） */
export function workflowEventsUrl(instanceId: string): string {
  return `/v1/workflow/instances/${instanceId}/events`
}
