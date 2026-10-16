import type { WorkflowNodeConfig, WorkflowNodeText, WorkflowNodeType } from '@/api/workflow'

/**
 * 画布节点元数据：调色板展示 + 新节点默认配置 + 节点 id 生成规则。
 *
 * <p>后端对画布是不透明透传（只校验 nodes / edges 是数组），所以这里的默认配置是
 * 前后端之间的约定，需与 docs/tech-solutions.md §2.3 的节点参数保持一致。</p>
 */

export interface WorkflowNodeMeta {
  label: string
  /** 调色板里的说明文字 */
  description: string
  /** 节点边框色（画布上按类型区分颜色） */
  color: string
  /**
   * 节点 id 前缀。生成的 id 形如 `llm_1`，用户写变量引用时会用到
   * （如 `{{outputs['llm_1'].text}}`），所以取可读的短前缀而不是雪花 ID。
   */
  idPrefix: string
  /**
   * 该节点类型产出的字段名，供变量选择器列出可引用项。
   *
   * <p>这是<b>后端契约</b>，值写死在各 `XxxNodeHandler.execute` 的 output 里，改后端要同步改这里
   * （不共用同一份来源是刻意的：前端不为几个字符串名去解析后端源码）。</p>
   *
   * <p>空数组表示该类型没有固定字段：开始节点输出即运行入参本身、结束节点输出是上游输出的合并，
   * 两者结构都随图而变，枚举不出来。选择器对这类节点不列字段，只提示改用其它引用方式。</p>
   */
  outputFields: string[]
  /** 新节点拖入画布时的默认配置 */
  defaultConfig: () => WorkflowNodeConfig
}

export const NODE_TYPE_META: Record<WorkflowNodeType, WorkflowNodeMeta> = {
  start: {
    label: '开始',
    description: '工作流入口，定义运行时需要传入的变量',
    color: '#67c23a',
    idPrefix: 'start',
    outputFields: [],
    defaultConfig: () => ({}),
  },
  end: {
    label: '结束',
    description: '工作流出口，决定最终返回给调用方的结果',
    color: '#909399',
    idPrefix: 'end',
    outputFields: [],
    defaultConfig: () => ({}),
  },
  llm: {
    label: 'LLM',
    description: '调用大模型，可引用上游节点的变量',
    color: '#409eff',
    idPrefix: 'llm',
    outputFields: ['text', 'finishReason', 'usage'],
    defaultConfig: () => ({ modelId: '', prompt: '' }),
  },
  knowledge_retrieval: {
    label: '知识检索',
    description: '在知识库中检索相关分段，作为下游 LLM 的上下文',
    color: '#13c2c2',
    idPrefix: 'kb',
    outputFields: ['text', 'sources'],
    defaultConfig: () => ({ kbIds: [], query: '', topK: 5, threshold: 0.5 }),
  },
  branch: {
    label: '条件分支',
    description: '按条件表达式把流程拆成多条分支',
    color: '#e6a23c',
    idPrefix: 'branch',
    outputFields: ['caseIndex', 'caseName'],
    defaultConfig: () => ({
      cases: [
        { label: '条件 1', expression: '' },
        { label: '默认', expression: 'default' },
      ],
    }),
  },
  aggregate: {
    label: '变量聚合',
    description: '把多个上游节点的输出拼成一段文本',
    color: '#9254de',
    idPrefix: 'agg',
    outputFields: ['text'],
    defaultConfig: () => ({ template: '' }),
  },
  http: {
    label: 'HTTP 请求',
    description: '调用外部接口并把响应交给下游节点',
    color: '#2f54eb',
    idPrefix: 'http',
    outputFields: ['status', 'body'],
    defaultConfig: () => ({ method: 'GET', url: '', headers: {}, body: '' }),
  },
  code: {
    label: '代码执行',
    description: '写一段表达式做数据加工（MVP 仅支持 SpEL，不执行任意代码）',
    color: '#606266',
    idPrefix: 'code',
    outputFields: ['text'],
    defaultConfig: () => ({ expression: '' }),
  },
  mcp: {
    label: 'MCP 工具',
    description: '调用已接入的 MCP 服务器上的工具',
    color: '#eb2f96',
    idPrefix: 'mcp',
    // 与 McpNodeHandler.execute 的 output 一一对应
    outputFields: ['text', 'structured', 'isError'],
    defaultConfig: () => ({ serverId: '', toolName: '', arguments: {} }),
  },
}

/** 调色板顺序（按编排时的典型顺序排列） */
export const NODE_TYPE_ORDER: WorkflowNodeType[] = [
  'start',
  'end',
  'llm',
  'knowledge_retrieval',
  'branch',
  'aggregate',
  'http',
  'mcp',
  'code',
]

/**
 * 生成不与 existingIds 冲突的节点 id，形如 `llm_1` / `llm_2`。
 *
 * <p>用可读 id 而非随机 id，是因为它会被写进变量引用表达式
 * （`{{outputs['llm_1'].text}}`），用户需要能在画布上对上号。</p>
 */
export function createNodeId(type: WorkflowNodeType, existingIds: Iterable<string>): string {
  const prefix = NODE_TYPE_META[type].idPrefix
  const used = new Set(existingIds)
  let index = 1
  while (used.has(`${prefix}_${index}`)) {
    index += 1
  }
  return `${prefix}_${index}`
}

/** 新建节点在画布上显示的默认文字 */
export function defaultNodeText(type: WorkflowNodeType, nodeId: string): string {
  return `${NODE_TYPE_META[type].label} (${nodeId})`
}

/**
 * 取节点显示文字。
 *
 * <p>LogicFlow 的 getGraphData() 把非空文字存成 `{x, y, value}`，所以读回后端存的
 * graphJson 时要兼容字符串与对象两种形态。</p>
 */
export function nodeTextOf(text: WorkflowNodeText | undefined): string {
  if (typeof text === 'string') return text
  return text?.value ?? ''
}
