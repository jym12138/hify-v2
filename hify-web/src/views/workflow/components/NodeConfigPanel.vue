<template>
  <div class="node-panel">
    <template v-if="node">
      <div class="panel-header">
        <div class="panel-title">
          <span class="panel-dot" :style="{ background: meta.color }" />
          {{ meta.label }}
        </div>
        <el-tag size="small" effect="plain">{{ node.id }}</el-tag>
      </div>

      <el-form label-position="top" size="small" class="panel-form">
        <el-form-item label="节点名称">
          <el-input
            v-model="label"
            maxlength="64"
            placeholder="显示在画布上的文字"
            @change="commitText"
          />
        </el-form-item>

        <!-- 开始 / 结束：MVP 无可配项 -->
        <template v-if="node.type === 'start' || node.type === 'end'">
          <el-alert type="info" :closable="false" show-icon>
            <template #title>{{ meta.description }}</template>
          </el-alert>
          <div class="panel-tip">
            运行时的入参 / 出参结构由执行引擎定义，接口落地后再补这里的表单。
          </div>
        </template>

        <!-- LLM -->
        <template v-else-if="node.type === 'llm'">
          <el-form-item label="模型">
            <el-select
              v-model="draft.modelId"
              placeholder="选择对话模型"
              filterable
              style="width: 100%"
              @change="commit"
            >
              <el-option v-for="m in modelOptions" :key="m.id" :value="m.id" :label="m.name">
                <span>{{ m.name }}</span>
                <span class="option-sub">{{ m.modelName }}</span>
              </el-option>
            </el-select>
            <div v-if="!modelOptions.length" class="panel-tip warn">
              暂无启用的对话模型，请先到「模型接入」新增 CHAT 类型模型。
            </div>
          </el-form-item>
          <el-form-item>
            <template #label>
              <span class="label-with-picker">
                提示词
                <VariablePicker
                  :upstream-nodes="upstreamNodes"
                  @insert="(text) => insertSimple('prompt', text)"
                />
              </span>
            </template>
            <el-input
              :ref="bindInput('prompt')"
              v-model="draft.prompt"
              type="textarea"
              :rows="8"
              placeholder="用 {{outputs['kb_1'].text}} 引用上游节点输出"
              @change="commit"
            />
          </el-form-item>
          <div class="panel-tip">引用上游变量：<code>{{ OUTPUT_REF_EXAMPLE }}</code></div>
        </template>

        <!-- 知识检索 -->
        <template v-else-if="node.type === 'knowledge_retrieval'">
          <el-form-item label="知识库">
            <el-select
              v-model="draft.kbIds"
              multiple
              filterable
              placeholder="选择一个或多个知识库"
              style="width: 100%"
              @change="commit"
            >
              <el-option v-for="kb in kbOptions" :key="kb.id" :value="kb.id" :label="kb.name" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <template #label>
              <span class="label-with-picker">
                检索内容
                <VariablePicker
                  :upstream-nodes="upstreamNodes"
                  @insert="(text) => insertSimple('query', text)"
                />
              </span>
            </template>
            <el-input
              :ref="bindInput('query')"
              v-model="draft.query"
              type="textarea"
              :rows="3"
              placeholder="留空则用用户提问；也可写 {{inputs.question}} 引用变量"
              @change="commit"
            />
          </el-form-item>
          <el-form-item label="Top-K">
            <el-input-number
              v-model="draft.topK"
              :min="1"
              :max="20"
              style="width: 100%"
              @change="commit"
            />
          </el-form-item>
          <el-form-item label="相似度阈值">
            <el-input-number
              v-model="draft.threshold"
              :min="0"
              :max="1"
              :step="0.05"
              :precision="2"
              style="width: 100%"
              @change="commit"
            />
          </el-form-item>
        </template>

        <!-- 条件分支 -->
        <template v-else-if="node.type === 'branch'">
          <div class="case-list">
            <div v-for="(item, index) in cases" :key="index" class="case-item">
              <div class="case-head">
                <el-input
                  v-model="item.label"
                  size="small"
                  maxlength="32"
                  placeholder="分支名"
                  @change="commitCases"
                />
                <el-button
                  v-if="!isDefaultCase(item)"
                  link
                  type="danger"
                  @click="removeCase(index)"
                >
                  删除
                </el-button>
              </div>
              <el-input
                :ref="bindInput(`case-${index}`)"
                v-model="item.expression"
                size="small"
                :disabled="isDefaultCase(item)"
                placeholder="如 {{outputs['llm_1'].text}} = code，或 #{inputs.score > 60}"
                @change="commitCases"
              >
                <template #suffix>
                  <VariablePicker
                    :upstream-nodes="upstreamNodes"
                    @insert="(text) => insertCaseExpression(index, text)"
                  />
                </template>
              </el-input>
            </div>
          </div>
          <el-button link type="primary" class="case-add" @click="addCase">
            + 添加分支
          </el-button>
          <!-- v-pre：{{ }} 是给后端的变量语法，别让 Vue 当成插值去求值 -->
          <div v-pre class="panel-tip">
            条件两种写法：文本比较 <code>{{outputs['llm_1'].text}} = code</code>（也可用
            <code>==</code> / <code>!=</code>），或复杂条件用 <code>#{inputs.score &gt; 60}</code>。<br />
            每条分支对应右侧一个连线锚点（从上到下按顺序）；最后一条是兜底分支，条件不成立时走它。
          </div>
        </template>

        <!-- 变量聚合 -->
        <template v-else-if="node.type === 'aggregate'">
          <el-form-item>
            <template #label>
              <span class="label-with-picker">
                聚合模板
                <VariablePicker
                  :upstream-nodes="upstreamNodes"
                  @insert="(text) => insertSimple('template', text)"
                />
              </span>
            </template>
            <el-input
              :ref="bindInput('template')"
              v-model="draft.template"
              type="textarea"
              :rows="8"
              placeholder="把上游输出拼成文本，如：&#10;背景：{{outputs['kb_1'].text}}&#10;问题：{{inputs.question}}"
              @change="commit"
            />
          </el-form-item>
        </template>

        <!-- HTTP 请求 -->
        <template v-else-if="node.type === 'http'">
          <el-form-item label="请求方法">
            <el-select v-model="draft.method" style="width: 100%" @change="commit">
              <el-option v-for="m in HTTP_METHODS" :key="m" :value="m" :label="m" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <template #label>
              <span class="label-with-picker">
                URL
                <VariablePicker
                  :upstream-nodes="upstreamNodes"
                  @insert="(text) => insertSimple('url', text)"
                />
              </span>
            </template>
            <el-input
              :ref="bindInput('url')"
              v-model="draft.url"
              placeholder="https://..."
              @change="commit"
            />
          </el-form-item>
          <el-form-item label="请求头">
            <div class="header-list">
              <div v-for="(row, index) in headers" :key="index" class="header-item">
                <el-input v-model="row.key" size="small" placeholder="Key" @change="commitHeaders" />
                <el-input
                  v-model="row.value"
                  size="small"
                  placeholder="Value"
                  @change="commitHeaders"
                />
                <el-button link type="danger" @click="removeHeader(index)">删除</el-button>
              </div>
            </div>
            <el-button link type="primary" @click="addHeader">+ 添加请求头</el-button>
          </el-form-item>
          <el-form-item>
            <template #label>
              <span class="label-with-picker">
                请求体
                <VariablePicker
                  :upstream-nodes="upstreamNodes"
                  @insert="(text) => insertSimple('body', text)"
                />
              </span>
            </template>
            <el-input
              :ref="bindInput('body')"
              v-model="draft.body"
              type="textarea"
              :rows="5"
              placeholder="JSON 字符串，可写 {{inputs.question}} 引用变量"
              @change="commit"
            />
          </el-form-item>
        </template>

        <!-- MCP 工具 -->
        <template v-else-if="node.type === 'mcp'">
          <el-form-item label="MCP 服务器">
            <el-select
              v-model="draft.serverId"
              placeholder="选择服务器"
              filterable
              style="width: 100%"
              @change="commitServer"
            >
              <el-option v-for="s in mcpServers" :key="s.id" :value="s.id" :label="s.name">
                <span>{{ s.name }}</span>
                <span v-if="s.status !== 'ENABLED'" class="option-sub">已停用</span>
              </el-option>
            </el-select>
            <div v-if="!mcpServers.length" class="panel-tip warn">
              还没有接入 MCP 服务器，请先到「MCP 服务」新增并同步工具。
            </div>
          </el-form-item>

          <el-form-item label="工具">
            <el-select
              v-model="draft.toolName"
              :loading="toolLoading"
              :disabled="!draft.serverId"
              placeholder="选择工具"
              filterable
              style="width: 100%"
              @change="commitTool"
            >
              <el-option
                v-for="t in toolOptions"
                :key="t.toolName"
                :value="t.toolName"
                :label="t.toolName"
              >
                <span>{{ t.toolName }}</span>
                <span v-if="t.title" class="option-sub">{{ t.title }}</span>
              </el-option>
            </el-select>
            <div
              v-if="draft.serverId && !toolLoading && !toolOptions.length"
              class="panel-tip warn"
            >
              该服务器还没有工具清单，请到「MCP 服务」页对它点一次「同步」。
            </div>
            <div v-else-if="toolMissing" class="panel-tip warn">
              已配置的工具「{{ draft.toolName }}」不在清单里（被删除或被屏蔽），运行时会报 9005，
              请重新选择。
            </div>
          </el-form-item>

          <McpToolParamsForm
            :tool="currentTool"
            :arguments="draft.arguments ?? {}"
            :upstream-nodes="upstreamNodes"
            @change="commitArguments"
          />

          <el-alert type="info" :closable="false" show-icon class="mcp-alert">
            <template #title>
              工具报错（isError）算<b>正常输出</b>、不算节点失败，用条件分支读 isError 自行路由。
            </template>
          </el-alert>
          <div class="panel-tip">
            节点输出：<code>text</code>（文本结果拼接）、<code>structured</code>（结构化结果）、
            <code>isError</code>。
          </div>
        </template>

        <!-- 代码执行 -->
        <template v-else-if="node.type === 'code'">
          <el-form-item>
            <template #label>
              <span class="label-with-picker">
                表达式
                <VariablePicker
                  :upstream-nodes="upstreamNodes"
                  @insert="(text) => insertSimple('expression', text)"
                />
              </span>
            </template>
            <el-input
              :ref="bindInput('expression')"
              v-model="draft.expression"
              type="textarea"
              :rows="8"
              placeholder="如 {{outputs['llm_1'].text}}.substring(0, 100)"
              @change="commit"
            />
          </el-form-item>
          <el-alert type="warning" :closable="false" show-icon>
            <template #title>
              MVP 不执行任意代码，只支持 SpEL 表达式（tech-solutions §2.10）。
            </template>
          </el-alert>
        </template>
      </el-form>

      <div class="panel-footer">
        <el-button link type="danger" @click="emit('remove')">删除节点</el-button>
      </div>
    </template>

    <div v-else class="panel-empty">
      <el-empty description="点击画布上的节点编辑配置" :image-size="70" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import type { ChatModelOption } from '@/api/system/app'
import type { KnowledgeBase } from '@/api/knowledge'
import { getEnabledMcpTools, type McpServerOption, type McpTool } from '@/api/mcp'
import type {
  WorkflowBranchCase,
  WorkflowGraphNode,
  WorkflowNodeConfig,
  WorkflowNodeType,
} from '@/api/workflow'
import { NODE_TYPE_META, nodeTextOf } from '../nodeMeta'
import McpToolParamsForm from './McpToolParamsForm.vue'
import VariablePicker from './VariablePicker.vue'

/**
 * 节点配置面板（画布右侧栏）。
 *
 * <p>面板自己持有草稿副本，改动通过 update 事件交给父组件写回 LogicFlow；
 * 提交时机刻意选 @change（失焦 / 选中）而不是 @input，避免每敲一个字就触发画布重渲染。</p>
 */

const props = defineProps<{
  /** 当前选中的节点；null 表示未选中 */
  node: WorkflowGraphNode | null
  modelOptions: ChatModelOption[]
  kbOptions: KnowledgeBase[]
  /** MCP 服务器下拉项（含已停用的：停用了也要能看出是哪个，只是运行时才报错） */
  mcpServers: McpServerOption[]
  /** 选中节点的祖先节点，变量选择器的可选来源（由画布页按边反向 BFS 算出） */
  upstreamNodes: { id: string; type: WorkflowNodeType }[]
}>()

const emit = defineEmits<{
  /** 增量更新：只带上改动的字段 */
  update: [patch: { text?: string; config?: WorkflowNodeConfig }]
  remove: []
}>()

const HTTP_METHODS = ['GET', 'POST', 'PUT', 'PATCH', 'DELETE']

/**
 * 变量引用示例。写成脚本常量而不是模板里的字符串字面量：
 * 里面的 `}}` 会被模板编译器当成插值结束符，直接写在模板里会解析报错。
 */
const OUTPUT_REF_EXAMPLE = "{{outputs['节点id'].text}}"

const meta = computed(() => NODE_TYPE_META[props.node?.type as WorkflowNodeType])

// ---------------- 草稿状态 ----------------

const draft = ref<WorkflowNodeConfig>({})
const label = ref('')
const cases = ref<WorkflowBranchCase[]>([])
const headers = ref<{ key: string; value: string }[]>([])

// MCP 节点的工具清单。声明放在 watch 之前：watch 带 immediate，回调在 setup 期间就会跑，
// 若 ref 声明在后面会撞上 TDZ。
const toolOptions = ref<McpTool[]>([])
const toolLoading = ref(false)

/** 只在切换节点时重置草稿：同节点重复点击不覆盖正在编辑的内容 */
watch(
  () => props.node?.id,
  () => {
    const config = props.node?.properties?.config
    draft.value = config ? (JSON.parse(JSON.stringify(config)) as WorkflowNodeConfig) : {}
    label.value = nodeTextOf(props.node?.text)
    cases.value = (draft.value.cases ?? []).map((item) => ({ ...item }))
    headers.value = Object.entries(draft.value.headers ?? {}).map(([key, value]) => ({
      key,
      value,
    }))
    // 切到 MCP 节点时要按已配的 serverId 拉一次工具清单，否则下拉是空的
    void loadTools(props.node?.type === 'mcp' ? (draft.value.serverId ?? '') : '')
  },
  { immediate: true },
)

function commit() {
  emit('update', { config: { ...draft.value } })
}

function commitText() {
  emit('update', { text: label.value })
}

// ---------------- 变量选择器 ----------------

/**
 * ElInput 实例的最小结构。
 *
 * <p>不用 element-plus 导出的 `InputInstance`：这里只用到底层 DOM 与 focus，
 * 自己声明结构能少一个对库内部类型的依赖，也不会因为库升级改类型名而挂。</p>
 */
interface InputInstance {
  input?: HTMLInputElement
  textarea?: HTMLTextAreaElement
  focus: () => void
}

/** 字段标识 → ElInput 实例。变量插入要靠它拿光标位置（ElInput 没暴露 selection API） */
const inputRefs = new Map<string, InputInstance>()

/**
 * 生成 el-input 的 :ref 回调。
 *
 * <p>只在拿到实例时写入、拿到 null 时<b>不删</b>：这个回调每次渲染都是新函数，Vue 会先拿
 * null 调旧函数再拿实例调新函数；若 null 时也删，就会把刚设好的实例又抹掉（顺序不保证）。
 * 残留的旧实例最多被覆盖一次，不会指向错误的输入框。</p>
 */
function bindInput(key: string) {
  return (el: unknown) => {
    if (el) inputRefs.set(key, el as InputInstance)
  }
}

/**
 * 把变量片段插到指定输入框的<b>光标处</b>。
 *
 * <p>不用「追加到末尾」：提示词模板里通常已有上下文，追加会插到不合适的位置。
 * 拿光标位置只能走底层 DOM，所以直接读 textarea / input 元素的 selectionStart。</p>
 *
 * @param fallback 拿不到 DOM 时的当前值（正常路径下用不到，仅作兜底，避免把字段清空）
 */
function insertInto(key: string, text: string, fallback: string, apply: (next: string) => void) {
  const dom = inputRefs.get(key)?.textarea ?? inputRefs.get(key)?.input
  const current = dom?.value ?? fallback
  const start = dom?.selectionStart ?? current.length
  const end = dom?.selectionEnd ?? current.length

  apply(current.slice(0, start) + text + current.slice(end))

  // 光标落到插入内容之后。必须等 v-model 把新值刷进 DOM 再设，
  // 否则会被随后的渲染用旧位置覆盖回去。
  nextTick(() => {
    const instance = inputRefs.get(key)
    const target = instance?.textarea ?? instance?.input
    if (!target || !instance) return
    const caret = start + text.length
    instance.focus()
    target.setSelectionRange(caret, caret)
  })
}

/** 单值字段（prompt / query / template / expression / url / body）的插入 */
type SimpleField = 'prompt' | 'query' | 'template' | 'expression' | 'url' | 'body'

function insertSimple(field: SimpleField, text: string) {
  insertInto(field, text, String(draft.value[field] ?? ''), (next) => {
    // 这些字段类型一致，但用联合键写下标 TS 会收紧成 never，转成宽松记录再写
    ;(draft.value as Record<string, unknown>)[field] = next
    commit()
  })
}

function insertCaseExpression(index: number, text: string) {
  insertInto(`case-${index}`, text, cases.value[index]?.expression ?? '', (next) => {
    const item = cases.value[index]
    if (!item) return
    item.expression = next
    commitCases()
  })
}

// ---------------- 条件分支 ----------------

/** 兜底分支：表达式固定为 default，不可编辑删除 */
function isDefaultCase(item: WorkflowBranchCase): boolean {
  return item.expression === 'default'
}

function commitCases() {
  // 分支数量影响锚点，必须立即写回（不像普通字段可以等失焦）
  draft.value.cases = cases.value.map((item) => ({ ...item }))
  commit()
}

function addCase() {
  // 插在兜底分支之前
  const insertAt = cases.value.findIndex(isDefaultCase)
  const position = insertAt === -1 ? cases.value.length : insertAt
  cases.value.splice(position, 0, { label: `条件 ${position + 1}`, expression: '' })
  commitCases()
}

function removeCase(index: number) {
  cases.value.splice(index, 1)
  commitCases()
}

// ---------------- HTTP 请求头 ----------------

function commitHeaders() {
  const map: Record<string, string> = {}
  for (const row of headers.value) {
    if (row.key.trim()) map[row.key.trim()] = row.value
  }
  draft.value.headers = map
  commit()
}

function addHeader() {
  headers.value.push({ key: '', value: '' })
}

function removeHeader(index: number) {
  headers.value.splice(index, 1)
  commitHeaders()
}

// ---------------- MCP 工具 ----------------

/** 当前选中的工具（参数表单要它的 inputSchema）；没选或清单里没有则为 null */
const currentTool = computed<McpTool | null>(
  () => toolOptions.value.find((t) => t.toolName === draft.value.toolName) ?? null,
)

/** 已配工具不在清单里（被删除或被屏蔽）：运行时才报 9005，这里提前提示 */
const toolMissing = computed(
  () =>
    Boolean(draft.value.toolName) &&
    !toolOptions.value.some((t) => t.toolName === draft.value.toolName),
)

/**
 * 拉某服务器下<b>启用中</b>的工具。
 *
 * <p>被屏蔽的工具不列：画布上选不了，就不会出现「配好了却跑不通」的节点。
 * 停用的服务器仍然列出来——要先能在画布上认出是哪一个，才知道去管理页重新打开。</p>
 */
async function loadTools(serverId: string) {
  if (!serverId) {
    toolOptions.value = []
    return
  }
  toolLoading.value = true
  try {
    toolOptions.value = await getEnabledMcpTools(serverId)
  } catch {
    // 下拉数据只服务配置表单，失败不阻塞面板
    toolOptions.value = []
  } finally {
    toolLoading.value = false
  }
}

/** 换服务器：工具与参数一并作废（参数是照着上一个工具的 schema 填的） */
function commitServer() {
  draft.value.toolName = ''
  draft.value.arguments = {}
  commit()
  void loadTools(draft.value.serverId ?? '')
}

/** 换工具：参数同样作废——两个工具的入参 schema 没有关系 */
function commitTool() {
  draft.value.arguments = {}
  commit()
}

function commitArguments(args: Record<string, unknown>) {
  draft.value.arguments = args
  commit()
}
</script>

<style scoped>
.node-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  padding: var(--space-3);
  overflow-y: auto;
}

.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  padding-bottom: var(--space-3);
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.panel-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

.panel-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.panel-form {
  padding-top: var(--space-3);
}

.panel-tip {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

/* 表单标签右侧挂变量选择器；行高比默认标签略大，靠 flex 对齐 */
.label-with-picker {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
}

.panel-tip.warn {
  color: var(--el-color-warning);
}

.mcp-alert {
  margin-bottom: var(--space-2);
}

.panel-tip code {
  padding: 0 3px;
  background: var(--el-fill-color-light);
  border-radius: 3px;
}

.panel-footer {
  margin-top: auto;
  padding-top: var(--space-3);
  border-top: 1px solid var(--el-border-color-lighter);
  text-align: right;
}

.panel-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 100%;
}

.case-list {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.case-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: var(--space-2);
  background: var(--el-fill-color-lighter);
  border-radius: 6px;
}

.case-head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.case-add {
  margin-top: var(--space-2);
}

.header-list {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.header-item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.option-sub {
  float: right;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
