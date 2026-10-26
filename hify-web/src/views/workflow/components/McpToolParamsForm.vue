<template>
  <div class="mcp-params">
    <Alert v-if="!tool">
      <Info class="size-4" />
      <AlertTitle>先选好服务器与工具，这里会按工具的入参 Schema 生成表单。</AlertTitle>
    </Alert>

    <template v-else>
      <div class="tool-head">
        <span class="tool-name">{{ tool.toolName }}</span>
        <span v-if="tool.title" class="tool-title">{{ tool.title }}</span>
      </div>
      <p v-if="tool.description" class="tool-desc">{{ tool.description }}</p>

      <Alert v-if="!fields.length">
        <Info class="size-4" />
        <AlertTitle>该工具不需要入参。</AlertTitle>
      </Alert>

      <div v-else class="param-form">
        <div v-for="(field, index) in fields" :key="field.name" class="param-field">
          <div class="param-label">
            <span class="param-name">{{ field.name }}</span>
            <Badge variant="outline">{{ field.typeLabel }}</Badge>
            <Badge v-if="field.required" variant="destructive">必填</Badge>
            <VariablePicker
              :upstream-nodes="upstreamNodes"
              @insert="(text) => insertVar(field, text)"
            />
          </div>

          <!-- 嵌套结构：退化成 JSON 文本域，不做子表单 -->
          <Textarea
            v-if="controlOf(field) === 'json'"
            :model-value="textOf(field)"
            :placeholder="JSON_PLACEHOLDER"
            class="min-h-24 font-mono text-xs"
            @change="(event: Event) => setValue(field.name, inputValue(event))"
          />

          <!-- 数字：值被写成变量表达式时退化成文本框（数字框塞不下 {{ }}） -->
          <HifyNumberInput
            v-else-if="controlOf(field) === 'number'"
            :model-value="numberOf(field.name)"
            :placeholder="NUMBER_PLACEHOLDER"
            class="w-full"
            @change="(value) => setValue(field.name, value)"
          />

          <!-- 布尔：同上，表达式态退化成文本框 -->
          <Switch
            v-else-if="controlOf(field) === 'switch'"
            :model-value="valueOf(field.name) === true"
            @update:model-value="(value: boolean) => setValue(field.name, value)"
          />

          <!--
            枚举：原生 datalist 而不是 Select，保留 el-select 的 allow-create 能力——
            枚举值之外仍可手输任意值（比如粘贴一个表达式）。
          -->
          <template v-else-if="controlOf(field) === 'select'">
            <Input
              :model-value="textOf(field)"
              :list="datalistId(index)"
              :placeholder="field.options?.length ? '选择或输入' : '输入取值'"
              @change="(event: Event) => setValue(field.name, inputValue(event))"
            />
            <datalist :id="datalistId(index)">
              <option v-for="opt in field.options ?? []" :key="opt" :value="opt" />
            </datalist>
          </template>

          <Input
            v-else
            :model-value="textOf(field)"
            :placeholder="TEXT_PLACEHOLDER"
            @change="(event: Event) => setValue(field.name, inputValue(event))"
          />

          <div v-if="field.description" class="param-desc">{{ field.description }}</div>
        </div>
      </div>

      <!-- v-pre：{{ }} 是给后端的变量语法，别让 Vue 当成插值去求值 -->
      <div v-pre class="param-tip">
        每个值都可以写 <code>{{outputs['节点id'].字段}}</code> 或 <code>{{inputs.键名}}</code>
        引用上游数据；留空的字段不会发给服务器。
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { Info } from '@lucide/vue'
import type { WorkflowNodeType } from '@/api/workflow'
import type { McpTool } from '@/api/mcp'
import { Alert, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Input } from '@/components/ui/input'
import { Switch } from '@/components/ui/switch'
import { Textarea } from '@/components/ui/textarea'
import HifyNumberInput from '@/components/hify-form/HifyNumberInput.vue'
import VariablePicker from './VariablePicker.vue'

/**
 * MCP 工具入参表单：按工具缓存的 `inputSchema` 生成字段。
 *
 * <p>无状态组件——值直接从 `arguments` 读、改完 emit 出整份新对象，自己不持有草稿。
 * 面板里已有草稿机制（NodeConfigPanel.draft），这里再来一层只会让两边不同步。</p>
 *
 * <p>控件按类型选，但有两条覆盖规则：</p>
 * <ul>
 *   <li><b>复杂结构</b>（array / object / oneOf / $ref）退化成 JSON 文本域，不生成子表单。
 *       值以字符串形式存进 arguments，由后端按 schema 解析——这正是
 *       {@code McpToolServiceImpl.normalizeArguments} 的约定。</li>
 *   <li><b>值已是变量表达式</b>（字符串且含 {@code {{ }}）时一律退化成文本框：
 *       数字框 / 开关塞不下表达式，硬渲染会显示成空值、一改就把表达式抹掉。</li>
 * </ul>
 *
 * <p>所有控件都在 <b>change（失焦）</b> 时提交，不在每次输入时提交——父组件会把整份
 * arguments 写回画布节点，逐字提交没必要。</p>
 */

const props = defineProps<{
  /** 选中的工具（含 inputSchema）；null 表示还没选工具 */
  tool: McpTool | null
  /** 当前入参对象（节点配置里的 config.arguments） */
  arguments: Record<string, unknown>
  /** 选中节点的祖先节点，变量选择器的可选来源 */
  upstreamNodes: { id: string; type: WorkflowNodeType }[]
}>()

const emit = defineEmits<{
  /** 整份替换：参数表单的改动总是落到 arguments 整体上 */
  change: [args: Record<string, unknown>]
}>()

/**
 * 提示文案里含 `{{ }}`，写成脚本常量再绑定。
 * 模板属性里虽然不会做插值，但把它和文本节点混在一处容易看错，统一从 JS 出更保险。
 */
const TEXT_PLACEHOLDER = '文本，可写 {{inputs.question}} 引用变量'
const NUMBER_PLACEHOLDER = '数字，如 5；也可写 {{inputs.count}}'
const JSON_PLACEHOLDER = 'JSON，如 {"a": 1}；也可写 {{inputs.filters}}'

/** 多个参数表单可能同页存在，datalist id 用实例前缀避免撞车 */
const uid = Math.random().toString(36).slice(2, 8)

function datalistId(index: number): string {
  return `mcp-param-${uid}-${index}`
}

function inputValue(event: Event): string {
  return (event.target as HTMLInputElement | HTMLTextAreaElement).value
}

// ---------------- schema → 字段 ----------------

interface ParamField {
  name: string
  /** schema 声明的类型（数组形式取第一个非 null 的）；识别不了记 any */
  type: string
  /** 类型徽标文案 */
  typeLabel: string
  required: boolean
  description: string
  /** 有 enum 时渲染可输入的下拉（仍可填任意值） */
  options: string[] | null
  /** 嵌套结构 → JSON 文本域 */
  complex: boolean
}

const TYPE_LABEL: Record<string, string> = {
  string: '文本',
  number: '数字',
  integer: '整数',
  boolean: '开关',
  array: '数组',
  object: '对象',
  any: '任意',
}

const COMPOSED_KEYS = ['oneOf', 'anyOf', 'allOf', '$ref']

const fields = computed<ParamField[]>(() => {
  const schema = props.tool?.inputSchema as Record<string, any> | undefined
  const properties = schema?.properties
  if (!properties || typeof properties !== 'object') return []

  const required = new Set<string>(
    Array.isArray(schema?.required) ? schema.required.filter((k: unknown) => typeof k === 'string') : [],
  )

  return Object.entries(properties as Record<string, any>).map(([name, raw]) => {
    const spec = (raw && typeof raw === 'object' ? raw : {}) as Record<string, any>
    const type = resolveType(spec)
    return {
      name,
      type,
      typeLabel: TYPE_LABEL[type] ?? type,
      required: required.has(name),
      description: typeof spec.description === 'string' ? spec.description : '',
      options: Array.isArray(spec.enum) ? spec.enum.map((v: unknown) => String(v)) : null,
      complex: type === 'array' || type === 'object' || COMPOSED_KEYS.some((k) => spec[k] != null),
    }
  })
})

/** 取类型名：`"type": ["string", "null"]` 这种联合只认第一个非 null 的 */
function resolveType(spec: Record<string, any>): string {
  const raw = spec.type
  if (typeof raw === 'string') return raw.toLowerCase()
  if (Array.isArray(raw)) {
    const first = raw.find((t: unknown) => typeof t === 'string' && t.toLowerCase() !== 'null')
    return typeof first === 'string' ? first.toLowerCase() : 'any'
  }
  return 'any'
}

// ---------------- 值读写 ----------------

function valueOf(name: string): unknown {
  return props.arguments?.[name]
}

/**
 * 写一个字段。
 *
 * <p>空值（空串 / null / undefined）<b>删键</b>而不是存空串：可选参数不传与传 `""`
 * 对服务器是两回事（如「按 name 过滤」传空串会变成按空名过滤）。</p>
 */
function setValue(name: string, value: unknown) {
  const next: Record<string, unknown> = { ...(props.arguments ?? {}) }
  if (value === undefined || value === null || value === '') delete next[name]
  else next[name] = value
  emit('change', next)
}

/** 控件取值：复杂结构的对象值按 JSON 文本回显，其余直接 String 化 */
function textOf(field: ParamField): string {
  const value = valueOf(field.name)
  if (value === undefined || value === null) return ''
  if (typeof value === 'string') return value
  if (field.complex) return JSON.stringify(value, null, 2)
  return String(value)
}

function numberOf(name: string): number | undefined {
  const value = valueOf(name)
  if (typeof value === 'number') return value
  if (typeof value === 'string' && value.trim() !== '' && Number.isFinite(Number(value))) {
    return Number(value)
  }
  return undefined
}

/** 值是否已是变量表达式（含 `{{`），决定要不要退化成文本框 */
function isExpression(name: string): boolean {
  const value = valueOf(name)
  return typeof value === 'string' && value.includes('{{')
}

type ControlKind = 'json' | 'number' | 'switch' | 'select' | 'text'

function controlOf(field: ParamField): ControlKind {
  if (field.complex) return 'json'
  if (isExpression(field.name)) return 'text'
  if (field.options) return 'select'
  if (field.type === 'number' || field.type === 'integer') return 'number'
  if (field.type === 'boolean') return 'switch'
  return 'text'
}

/**
 * 插入变量引用。
 *
 * <p>追加而不是按光标插入：参数值绝大多数就是「整串一个引用」，且一个工具可能有十几个参数，
 * 为每个都维护输入框 ref 只为拿光标位置不划算（面板里的长文本字段才值得那么做）。
 * 已有内容时补一个空格分隔，避免和前一段文本粘在一起。</p>
 */
function insertVar(field: ParamField, text: string) {
  const current = textOf(field)
  if (!current) {
    setValue(field.name, text)
    return
  }
  setValue(field.name, current.endsWith(' ') ? current + text : `${current} ${text}`)
}
</script>

<style scoped>
.mcp-params {
  width: 100%;
}

.tool-head {
  display: flex;
  align-items: baseline;
  gap: var(--space-2);
  padding-bottom: var(--space-2);
  border-bottom: 1px solid var(--color-border);
}

.tool-name {
  font-family: var(--font-mono, monospace);
  font-size: 13px;
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-1);
}

.tool-title {
  font-size: 12px;
  color: var(--color-text-3);
}

.tool-desc {
  margin: var(--space-2) 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-3);
}

.param-form {
  padding-top: var(--space-3);
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.param-field {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

/* 字段标签：名称 + 类型徽标 + 变量选择器 */
.param-label {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-1);
  font-size: 12px;
  line-height: 1.4;
  color: var(--color-text-2);
}

.param-name {
  font-family: var(--font-mono, monospace);
  color: var(--color-text-1);
  word-break: break-all;
}

.param-desc {
  width: 100%;
  font-size: 12px;
  line-height: 1.5;
  color: var(--color-text-3);
}

.param-tip {
  margin-top: var(--space-2);
  font-size: 12px;
  line-height: 1.5;
  color: var(--color-text-3);
}

.param-tip code {
  padding: 0 3px;
  background: var(--color-bg-secondary);
  border-radius: 3px;
}
</style>
