<template>
  <div class="mcp-params">
    <el-alert
      v-if="!tool"
      type="info"
      :closable="false"
      show-icon
      title="先选好服务器与工具，这里会按工具的入参 Schema 生成表单。"
    />

    <template v-else>
      <div class="tool-head">
        <span class="tool-name">{{ tool.toolName }}</span>
        <span v-if="tool.title" class="tool-title">{{ tool.title }}</span>
      </div>
      <p v-if="tool.description" class="tool-desc">{{ tool.description }}</p>

      <el-alert
        v-if="!fields.length"
        type="info"
        :closable="false"
        show-icon
        title="该工具不需要入参。"
      />

      <el-form v-else label-position="top" size="small" class="param-form">
        <el-form-item v-for="field in fields" :key="field.name">
          <template #label>
            <span class="param-label">
              <span class="param-name">{{ field.name }}</span>
              <el-tag size="small" type="info" effect="plain">{{ field.typeLabel }}</el-tag>
              <el-tag v-if="field.required" size="small" type="danger" effect="plain">必填</el-tag>
              <VariablePicker
                :upstream-nodes="upstreamNodes"
                @insert="(text) => insertVar(field, text)"
              />
            </span>
          </template>

          <!-- 嵌套结构：退化成 JSON 文本域，不做子表单 -->
          <el-input
            v-if="controlOf(field) === 'json'"
            :model-value="textOf(field)"
            type="textarea"
            :rows="4"
            :placeholder="JSON_PLACEHOLDER"
            @change="(value: string) => setValue(field.name, value)"
          />

          <!-- 数字：值被写成变量表达式时退化成文本框（el-input-number 塞不下 {{ }}） -->
          <el-input-number
            v-else-if="controlOf(field) === 'number'"
            :model-value="numberOf(field.name)"
            :controls="false"
            :placeholder="NUMBER_PLACEHOLDER"
            style="width: 100%"
            @change="(value: number | undefined) => setValue(field.name, value)"
          />

          <!-- 布尔：同上，表达式态退化成文本框 -->
          <el-switch
            v-else-if="controlOf(field) === 'switch'"
            :model-value="valueOf(field.name) === true"
            @change="(value: boolean | string | number) => setValue(field.name, value)"
          />

          <el-select
            v-else-if="controlOf(field) === 'select'"
            :model-value="textOf(field)"
            filterable
            allow-create
            default-first-option
            :placeholder="field.options?.length ? '选择或输入' : '输入取值'"
            style="width: 100%"
            @change="(value: string) => setValue(field.name, value)"
          >
            <el-option v-for="opt in field.options ?? []" :key="opt" :value="opt" :label="opt" />
          </el-select>

          <el-input
            v-else
            :model-value="textOf(field)"
            :placeholder="TEXT_PLACEHOLDER"
            @change="(value: string) => setValue(field.name, value)"
          />

          <div v-if="field.description" class="param-desc">{{ field.description }}</div>
        </el-form-item>
      </el-form>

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
import type { WorkflowNodeType } from '@/api/workflow'
import type { McpTool } from '@/api/mcp'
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
 *       el-input-number / el-switch 塞不下表达式，硬渲染会显示成空值、一改就把表达式抹掉。</li>
 * </ul>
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

// ---------------- schema → 字段 ----------------

interface ParamField {
  name: string
  /** schema 声明的类型（数组形式取第一个非 null 的）；识别不了记 any */
  type: string
  /** 类型徽标文案 */
  typeLabel: string
  required: boolean
  description: string
  /** 有 enum 时渲染下拉（allow-create，仍可填表达式） */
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
 * 为每个都维护 el-input ref 只为拿光标位置不划算（面板里的长文本字段才值得那么做）。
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
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.tool-name {
  font-family: var(--font-mono, monospace);
  font-size: 13px;
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

.tool-title {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.tool-desc {
  margin: var(--space-2) 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.param-form {
  padding-top: var(--space-2);
}

/* 表单标签右侧挂类型徽标与变量选择器 */
.param-label {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-1);
  line-height: 1.4;
}

.param-name {
  font-family: var(--font-mono, monospace);
  word-break: break-all;
}

.param-desc {
  width: 100%;
  margin-top: 2px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

.param-tip {
  margin-top: var(--space-2);
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

.param-tip code {
  padding: 0 3px;
  background: var(--el-fill-color-light);
  border-radius: 3px;
}
</style>
