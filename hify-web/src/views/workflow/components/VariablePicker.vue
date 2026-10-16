<template>
  <el-popover
    ref="popoverRef"
    trigger="click"
    placement="bottom-end"
    :width="300"
    :disabled="!hasUpstream"
  >
    <template #reference>
      <el-button link type="primary" size="small" class="picker-trigger" :disabled="!hasUpstream">
        变量
      </el-button>
    </template>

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
            <el-tag
              v-for="field in metaOf(node.type).outputFields"
              :key="field"
              size="small"
              class="var-field"
              @click="pickOutput(node.id, field)"
            >
              {{ field }}
            </el-tag>
          </div>
          <div v-else class="var-node-tip">
            {{ noFieldTip(node.type) }}
          </div>
        </div>
      </template>

      <div class="var-section-title">运行入参</div>
      <div class="var-input-row">
        <el-input
          v-model="inputKey"
          size="small"
          placeholder="键名，如 question"
          @keyup.enter="pickInput"
        />
        <el-button size="small" @click="pickInput">插入</el-button>
      </div>
      <!-- v-pre：{{ }} 是给后端的变量语法，别让 Vue 当成插值去求值 -->
      <div v-pre class="var-node-tip">
        入参是自由 JSON、没有固定结构，所以只给前缀：填键名插入
        <code>{{inputs.question}}</code>，留空插入 <code>{{inputs.}}</code> 后自己补键名。
      </div>
    </div>
  </el-popover>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type { WorkflowNodeType } from '@/api/workflow'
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

const popoverRef = ref<{ hide: () => void } | null>(null)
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
  popoverRef.value?.hide()
}

function pickInput() {
  const key = inputKey.value.trim()
  emit('insert', key ? `{{inputs.${key}}}` : '{{inputs.}}')
  inputKey.value = ''
  popoverRef.value?.hide()
}
</script>

<style scoped>
.picker-trigger {
  flex-shrink: 0;
}

.var-picker {
  max-height: 320px;
  overflow-y: auto;
}

.var-empty {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.var-section-title {
  margin: 4px 0;
  font-size: 12px;
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-secondary);
}

.var-node {
  padding: 6px 0;
  border-top: 1px solid var(--el-border-color-lighter);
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
  color: var(--el-text-color-primary);
}

.var-node-label {
  color: var(--el-text-color-secondary);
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

.var-node-tip {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

.var-node-tip code {
  padding: 0 3px;
  background: var(--el-fill-color-light);
  border-radius: 3px;
}

.var-input-row {
  display: flex;
  align-items: center;
  gap: 6px;
}
</style>
