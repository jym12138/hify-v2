<template>
  <Popover v-model:open="open">
    <PopoverTrigger as-child>
      <Button
        type="button"
        variant="link"
        size="sm"
        class="h-auto shrink-0 p-0"
        :disabled="!hasUpstream"
      >
        变量
      </Button>
    </PopoverTrigger>

    <PopoverContent align="end" class="w-[300px] p-3">
      <div class="var-picker">
        <div v-if="!hasUpstream" class="var-empty">没有上游节点可引用</div>

        <template v-else>
          <div class="var-section-title">上游节点</div>
          <div v-for="node in upstreamNodes" :key="node.id" class="var-node">
            <div class="var-node-head">
              <span class="var-dot" :style="{ background: metaOf(node.type).color }" />
              <span class="var-node-id">{{ node.id }}</span>
              <span class="var-node-label">{{ metaOf(node.type).label }}</span>
            </div>
            <div v-if="metaOf(node.type).outputFields.length" class="var-fields">
              <Badge
                v-for="field in metaOf(node.type).outputFields"
                :key="field"
                variant="outline"
                class="var-field"
                @click="pickOutput(node.id, field)"
              >
                {{ field }}
              </Badge>
            </div>
            <div v-else class="var-node-tip">
              {{ noFieldTip(node.type) }}
            </div>
          </div>
        </template>

        <div class="var-section-title">运行入参</div>
        <div class="var-input-row">
          <Input
            v-model="inputKey"
            placeholder="键名，如 question"
            class="h-7 flex-1"
            @keyup.enter="pickInput"
          />
          <Button type="button" variant="outline" size="sm" @click="pickInput">插入</Button>
        </div>
        <!-- v-pre：{{ }} 是给后端的变量语法，别让 Vue 当成插值去求值 -->
        <div v-pre class="var-node-tip">
          入参是自由 JSON、没有固定结构，所以只给前缀：填键名插入
          <code>{{inputs.question}}</code>，留空插入 <code>{{inputs.}}</code> 后自己补键名。
        </div>
      </div>
    </PopoverContent>
  </Popover>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type { WorkflowNodeType } from '@/api/workflow'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover'
import { NODE_TYPE_META } from '../nodeMeta'

/**
 * 变量选择器：列出上游节点及其输出字段，点一下把引用片段交给父组件插入到输入框光标处。
 *
 * <p>只列<b>上游（祖先）节点</b>，不列全图节点。运行时变量作用域就是「已完成的上游」，
 * 引用旁支或下游节点一定取不到值——列出来等于挖坑。</p>
 *
 * <p>组件自身不碰输入框，只 emit 出待插入的文本；光标位置由父组件负责
 * （NodeConfigPanel 持有各输入框的 ref）。</p>
 */

const props = defineProps<{
  /** 选中节点的祖先节点（不含自己） */
  upstreamNodes: { id: string; type: WorkflowNodeType }[]
}>()

const emit = defineEmits<{
  /** 待插入到光标处的变量引用片段 */
  insert: [text: string]
}>()

const open = ref(false)
const inputKey = ref('')

const hasUpstream = computed(() => props.upstreamNodes.length > 0)

function metaOf(type: WorkflowNodeType) {
  return NODE_TYPE_META[type]
}

function noFieldTip(type: WorkflowNodeType): string {
  if (type === 'start') return '输出即运行入参，用下方「运行入参」引用'
  if (type === 'end') return '结束节点没有下游，无需引用'
  return '该类型无固定输出字段'
}

function pickOutput(nodeId: string, field: string) {
  emit('insert', `{{outputs['${nodeId}'].${field}}}`)
  open.value = false
}

function pickInput() {
  const key = inputKey.value.trim()
  emit('insert', key ? `{{inputs.${key}}}` : `{{inputs.}}`)
  inputKey.value = ''
  open.value = false
}
</script>

<style scoped>
.var-picker {
  max-height: 320px;
  overflow-y: auto;
}

.var-empty {
  font-size: 12px;
  color: var(--color-text-3);
}

.var-section-title {
  margin: 4px 0;
  font-size: 12px;
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-3);
}

.var-node {
  padding: 6px 0;
  border-top: 1px solid var(--color-border);
}

.var-node-head {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
}

.var-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.var-node-id {
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-1);
}

.var-node-label {
  color: var(--color-text-3);
}

.var-fields {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 4px;
}

.var-field {
  cursor: pointer;
}

.var-field:hover {
  border-color: var(--color-border-strong);
  background: var(--color-bg-secondary);
}

.var-node-tip {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--color-text-3);
}

.var-node-tip code {
  padding: 0 3px;
  font-family: var(--font-family-mono, ui-monospace, SFMono-Regular, Menlo, monospace);
  background: var(--color-bg-secondary);
  border-radius: 3px;
}

.var-input-row {
  display: flex;
  align-items: center;
  gap: 6px;
}
</style>
