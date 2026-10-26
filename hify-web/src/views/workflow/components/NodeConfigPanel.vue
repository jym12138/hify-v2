<template>
  <div class="node-panel">
    <template v-if="node">
      <div class="panel-header">
        <div class="panel-title">
          <span class="panel-dot" :style="{ background: meta.color }" />
          {{ meta.label }}
        </div>
        <Badge variant="outline">{{ node.id }}</Badge>
      </div>

      <div class="panel-form">
        <div class="panel-field">
          <div class="panel-label">节点名称</div>
          <Input
            v-model="label"
            maxlength="64"
            placeholder="显示在画布上的文字"
            @change="commitText"
          />
        </div>

        <!-- 开始 / 结束：MVP 无可配项 -->
        <template v-if="node.type === 'start' || node.type === 'end'">
          <Alert class="alert-info">
            <Info class="size-4" />
            <AlertTitle>{{ meta.description }}</AlertTitle>
          </Alert>
          <div class="panel-tip">
            运行时的入参 / 出参结构由执行引擎定义，接口落地后再补这里的表单。
          </div>
        </template>

        <!-- LLM -->
        <template v-else-if="node.type === 'llm'">
          <div class="panel-field">
            <div class="panel-label">模型</div>
            <Select v-model="draft.modelId" @update:model-value="commit">
              <SelectTrigger class="w-full">
                <SelectValue placeholder="选择对话模型" />
              </SelectTrigger>
              <SelectContent position="popper">
                <SelectItem v-for="m in modelOptions" :key="m.id" :value="m.id">
                  <span>{{ m.name }}</span>
                  <span class="option-sub">{{ m.modelName }}</span>
                </SelectItem>
              </SelectContent>
            </Select>
            <div v-if="!modelOptions.length" class="panel-tip warn">
              暂无启用的对话模型，请先到「模型接入」新增 CHAT 类型模型。
            </div>
          </div>
          <div class="panel-field">
            <div class="panel-label label-with-picker">
              <span>提示词</span>
              <VariablePicker
                :upstream-nodes="upstreamNodes"
                @insert="(text) => insertSimple('prompt', text)"
              />
            </div>
            <Textarea
              :ref="bindInput('prompt')"
              v-model="draft.prompt"
              class="min-h-[168px]"
              placeholder="用 {{outputs['kb_1'].text}} 引用上游节点输出"
              @change="commit"
            />
          </div>
          <div class="panel-tip">引用上游变量：<code>{{ OUTPUT_REF_EXAMPLE }}</code></div>
        </template>

        <!-- 知识检索 -->
        <template v-else-if="node.type === 'knowledge_retrieval'">
          <div class="panel-field">
            <div class="panel-label">知识库</div>
            <HifyMultiSelect
              :model-value="draft.kbIds ?? []"
              :options="kbOptions.map((kb) => ({ value: kb.id, label: kb.name }))"
              placeholder="选择一个或多个知识库"
              @update:model-value="commitKbIds"
            />
          </div>
          <div class="panel-field">
            <div class="panel-label label-with-picker">
              <span>检索内容</span>
              <VariablePicker
                :upstream-nodes="upstreamNodes"
                @insert="(text) => insertSimple('query', text)"
              />
            </div>
            <Textarea
              :ref="bindInput('query')"
              v-model="draft.query"
              class="min-h-20"
              placeholder="留空则用用户提问；也可写 {{inputs.question}} 引用变量"
              @change="commit"
            />
          </div>
          <div class="panel-field">
            <div class="panel-label">Top-K</div>
            <HifyNumberInput
              v-model="draft.topK"
              :min="1"
              :max="20"
              class="w-full"
              @change="commit"
            />
          </div>
          <div class="panel-field">
            <div class="panel-label">相似度阈值</div>
            <HifyNumberInput
              v-model="draft.threshold"
              :min="0"
              :max="1"
              :step="0.05"
              :precision="2"
              class="w-full"
              @change="commit"
            />
          </div>
        </template>

        <!-- 条件分支 -->
        <template v-else-if="node.type === 'branch'">
          <div class="case-list">
            <div v-for="(item, index) in cases" :key="index" class="case-item">
              <div class="case-head">
                <Input
                  v-model="item.label"
                  maxlength="32"
                  placeholder="分支名"
                  class="h-7 flex-1"
                  @change="commitCases"
                />
                <Button
                  v-if="!isDefaultCase(item)"
                  type="button"
                  variant="link"
                  size="sm"
                  class="h-auto shrink-0 p-0 text-destructive"
                  @click="removeCase(index)"
                >
                  删除
                </Button>
              </div>
              <div class="case-expr">
                <Input
                  :ref="bindInput(`case-${index}`)"
                  v-model="item.expression"
                  class="h-7 flex-1 font-mono text-xs"
                  :disabled="isDefaultCase(item)"
                  placeholder="如 {{outputs['llm_1'].text}} = code，或 #{inputs.score > 60}"
                  @change="commitCases"
                />
                <VariablePicker
                  :upstream-nodes="upstreamNodes"
                  @insert="(text) => insertCaseExpression(index, text)"
                />
              </div>
            </div>
          </div>
          <Button
            type="button"
            variant="link"
            size="sm"
            class="mt-2 h-auto self-start p-0"
            @click="addCase"
          >
            + 添加分支
          </Button>
          <!-- v-pre：{{ }} 是给后端的变量语法，别让 Vue 当成插值去求值 -->
          <div v-pre class="panel-tip">
            条件两种写法：文本比较 <code>{{outputs['llm_1'].text}} = code</code>（也可用
            <code>==</code> / <code>!=</code>），或复杂条件用 <code>#{inputs.score &gt; 60}</code>。<br />
            每条分支对应右侧一个连线锚点（从上到下按顺序）；最后一条是兜底分支，条件不成立时走它。
          </div>
        </template>

        <!-- 变量聚合 -->
        <template v-else-if="node.type === 'aggregate'">
          <div class="panel-field">
            <div class="panel-label label-with-picker">
              <span>聚合模板</span>
              <VariablePicker
                :upstream-nodes="upstreamNodes"
                @insert="(text) => insertSimple('template', text)"
              />
            </div>
            <Textarea
              :ref="bindInput('template')"
              v-model="draft.template"
              class="min-h-[168px]"
              placeholder="把上游输出拼成文本，如：&#10;背景：{{outputs['kb_1'].text}}&#10;问题：{{inputs.question}}"
              @change="commit"
            />
          </div>
        </template>

        <!-- HTTP 请求 -->
        <template v-else-if="node.type === 'http'">
          <div class="panel-field">
            <div class="panel-label">请求方法</div>
            <Select v-model="draft.method" @update:model-value="commit">
              <SelectTrigger class="w-full">
                <SelectValue placeholder="选择请求方法" />
              </SelectTrigger>
              <SelectContent position="popper">
                <SelectItem v-for="m in HTTP_METHODS" :key="m" :value="m">{{ m }}</SelectItem>
              </SelectContent>
            </Select>
          </div>
          <div class="panel-field">
            <div class="panel-label label-with-picker">
              <span>URL</span>
              <VariablePicker
                :upstream-nodes="upstreamNodes"
                @insert="(text) => insertSimple('url', text)"
              />
            </div>
            <Input
              :ref="bindInput('url')"
              v-model="draft.url"
              placeholder="https://..."
              @change="commit"
            />
          </div>
          <div class="panel-field">
            <div class="panel-label">请求头</div>
            <div class="header-list">
              <div v-for="(row, index) in headers" :key="index" class="header-item">
                <Input
                  v-model="row.key"
                  placeholder="Key"
                  class="h-7"
                  @change="commitHeaders"
                />
                <Input
                  v-model="row.value"
                  placeholder="Value"
                  class="h-7"
                  @change="commitHeaders"
                />
                <Button
                  type="button"
                  variant="link"
                  size="sm"
                  class="h-auto shrink-0 p-0 text-destructive"
                  @click="removeHeader(index)"
                >
                  删除
                </Button>
              </div>
            </div>
            <Button
              type="button"
              variant="link"
              size="sm"
              class="h-auto self-start p-0"
              @click="addHeader"
            >
              + 添加请求头
            </Button>
          </div>
          <div class="panel-field">
            <div class="panel-label label-with-picker">
              <span>请求体</span>
              <VariablePicker
                :upstream-nodes="upstreamNodes"
                @insert="(text) => insertSimple('body', text)"
              />
            </div>
            <Textarea
              :ref="bindInput('body')"
              v-model="draft.body"
              class="min-h-[120px] font-mono text-xs"
              placeholder="JSON 字符串，可写 {{inputs.question}} 引用变量"
              @change="commit"
            />
          </div>
        </template>

        <!-- MCP 工具 -->
        <template v-else-if="node.type === 'mcp'">
          <div class="panel-field">
            <div class="panel-label">MCP 服务器</div>
            <Select v-model="draft.serverId" @update:model-value="commitServer">
              <SelectTrigger class="w-full">
                <SelectValue placeholder="选择服务器" />
              </SelectTrigger>
              <SelectContent position="popper">
                <SelectItem v-for="s in mcpServers" :key="s.id" :value="s.id">
                  <span>{{ s.name }}</span>
                  <span v-if="s.status !== 'ENABLED'" class="option-sub">已停用</span>
                </SelectItem>
              </SelectContent>
            </Select>
            <div v-if="!mcpServers.length" class="panel-tip warn">
              还没有接入 MCP 服务器，请先到「MCP 服务」新增并同步工具。
            </div>
          </div>

          <div class="panel-field">
            <div class="panel-label">
              工具
              <Loader2 v-if="toolLoading" class="size-3.5 animate-spin" />
            </div>
            <Select
              v-model="draft.toolName"
              :disabled="!draft.serverId"
              @update:model-value="commitTool"
            >
              <SelectTrigger class="w-full">
                <SelectValue placeholder="选择工具" />
              </SelectTrigger>
              <SelectContent position="popper">
                <SelectItem v-for="t in toolOptions" :key="t.toolName" :value="t.toolName">
                  <span>{{ t.toolName }}</span>
                  <span v-if="t.title" class="option-sub">{{ t.title }}</span>
                </SelectItem>
              </SelectContent>
            </Select>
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
          </div>

          <McpToolParamsForm
            :tool="currentTool"
            :arguments="draft.arguments ?? {}"
            :upstream-nodes="upstreamNodes"
            @change="commitArguments"
          />

          <Alert>
            <Info class="size-4" />
            <AlertTitle>
              工具报错（isError）算<b>正常输出</b>、不算节点失败，用条件分支读 isError 自行路由。
            </AlertTitle>
          </Alert>
          <div class="panel-tip">
            节点输出：<code>text</code>（文本结果拼接）、<code>structured</code>（结构化结果）、
            <code>isError</code>。
          </div>
        </template>

        <!-- 代码执行 -->
        <template v-else-if="node.type === 'code'">
          <div class="panel-field">
            <div class="panel-label label-with-picker">
              <span>表达式</span>
              <VariablePicker
                :upstream-nodes="upstreamNodes"
                @insert="(text) => insertSimple('expression', text)"
              />
            </div>
            <Textarea
              :ref="bindInput('expression')"
              v-model="draft.expression"
              class="min-h-[168px] font-mono text-xs"
              placeholder="如 {{outputs['llm_1'].text}}.substring(0, 100)"
              @change="commit"
            />
          </div>
          <Alert class="alert-warning">
            <TriangleAlert class="size-4" />
            <AlertTitle>MVP 不执行任意代码，只支持 SpEL 表达式（tech-solutions §2.10）。</AlertTitle>
          </Alert>
        </template>
      </div>

      <div class="panel-footer">
        <Button
          type="button"
          variant="link"
          size="sm"
          class="h-auto p-0 text-destructive"
          @click="emit('remove')"
        >
          删除节点
        </Button>
      </div>
    </template>

    <div v-else class="panel-empty">
      <HifyEmpty description="点击画布上的节点编辑配置" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { Info, Loader2, TriangleAlert } from '@lucide/vue'
import type { ChatModelOption } from '@/api/system/app'
import type { KnowledgeBase } from '@/api/knowledge'
import { getEnabledMcpTools, type McpServerOption, type McpTool } from '@/api/mcp'
import type {
  WorkflowBranchCase,
  WorkflowGraphNode,
  WorkflowNodeConfig,
  WorkflowNodeType,
} from '@/api/workflow'
import HifyEmpty from '@/components/HifyEmpty.vue'
import HifyMultiSelect from '@/components/hify-form/HifyMultiSelect.vue'
import HifyNumberInput from '@/components/hify-form/HifyNumberInput.vue'
import { Alert, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Textarea } from '@/components/ui/textarea'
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

/** 多选知识库：整份数组写回（HifyMultiSelect 不就地改数组） */
function commitKbIds(next: string[]) {
  draft.value.kbIds = next
  commit()
}

// ---------------- 变量选择器 ----------------

/** 能承载光标的原生输入元素（shadcn Input / Textarea 的根节点） */
type TextControl = HTMLInputElement | HTMLTextAreaElement

/** 字段标识 → 原生输入元素。变量插入要靠它拿光标位置 */
const inputRefs = new Map<string, TextControl>()

/**
 * 生成输入框的 :ref 回调。
 *
 * <p>shadcn 的 Input / Textarea 是组件，模板 ref 拿到的是组件实例，真正的输入元素在 `$el`；
 * 这里两种形态都接住，父组件不用关心。</p>
 *
 * <p>只在拿到实例时写入、拿到 null 时<b>不删</b>：这个回调每次渲染都是新函数，Vue 会先拿
 * null 调旧函数再拿实例调新函数；若 null 时也删，就会把刚设好的实例又抹掉（顺序不保证）。
 * 残留的旧实例最多被覆盖一次，不会指向错误的输入框。</p>
 */
function bindInput(key: string) {
  return (el: unknown) => {
    if (!el) return
    const node =
      el instanceof HTMLInputElement || el instanceof HTMLTextAreaElement
        ? el
        : ((el as { $el?: unknown }).$el as unknown)
    if (node instanceof HTMLInputElement || node instanceof HTMLTextAreaElement) {
      inputRefs.set(key, node)
    }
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
  const dom = inputRefs.get(key)
  const current = dom?.value ?? fallback
  const start = dom?.selectionStart ?? current.length
  const end = dom?.selectionEnd ?? current.length

  apply(current.slice(0, start) + text + current.slice(end))

  // 光标落到插入内容之后。必须等 v-model 把新值刷进 DOM 再设，
  // 否则会被随后的渲染用旧位置覆盖回去。
  nextTick(() => {
    const target = inputRefs.get(key)
    if (!target) return
    const caret = start + text.length
    target.focus()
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
  border-bottom: 1px solid var(--color-border);
}

.panel-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-1);
}

.panel-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.panel-form {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding-top: var(--space-3);
}

.panel-field {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.panel-label {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  font-weight: var(--font-weight-medium, 500);
  line-height: 1.4;
  color: var(--color-text-2);
}

.panel-tip {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--color-text-3);
}

/* 表单标签右侧挂变量选择器；行高比默认标签略大，靠 flex 对齐 */
.label-with-picker {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
}

.panel-tip.warn {
  color: var(--color-warning);
}

.alert-info {
  border-color: transparent;
  background: var(--color-info-subtle);
  color: var(--color-info-subtle-foreground);
}

.alert-warning {
  border-color: transparent;
  background: var(--color-warning-subtle);
  color: var(--color-warning-subtle-foreground);
}

.panel-tip code {
  padding: 0 3px;
  background: var(--color-bg-secondary);
  border-radius: 3px;
}

.panel-footer {
  margin-top: auto;
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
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
  background: var(--color-bg-secondary);
  border-radius: 6px;
}

.case-head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.case-expr {
  display: flex;
  align-items: center;
  gap: var(--space-2);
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

/* 下拉项里右对齐；触发器里的选中值不是 flex 布局，靠 padding 兜住间距 */
.option-sub {
  margin-left: auto;
  padding-left: 6px;
  color: var(--color-text-3);
  font-size: 12px;
}
</style>
