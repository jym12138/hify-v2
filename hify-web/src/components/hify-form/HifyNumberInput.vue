<template>
  <Input
    type="number"
    :model-value="modelValue"
    :min="min"
    :max="max"
    :step="step"
    :disabled="disabled"
    :class="clampClass"
    @update:model-value="handleInput"
    @blur="handleBlur"
  />
</template>

<script setup lang="ts">
import { Input } from '@/components/ui/input'

/** 替代 el-input-number 的轻量数字输入：只负责取值 / 失焦时按 min/max/precision 收敛 */
const props = withDefaults(
  defineProps<{
    modelValue?: number | string
    min?: number
    max?: number
    step?: number
    /** 小数位，失焦时四舍五入 */
    precision?: number
    disabled?: boolean
    /** 宽度控制，默认固定 9rem */
    class?: string
  }>(),
  {
    step: 1,
    disabled: false,
    class: 'w-36',
  },
)

const emit = defineEmits<{
  'update:modelValue': [value: number | undefined]
  /** 失焦时提交（对齐 el-input-number 的 change 语义，值可能因清空而为 undefined） */
  change: [value: number | undefined]
}>()

const clampClass = props.class

function handleInput(value: string | number) {
  if (value === '') {
    // 清空 = 没有值，与 el-input-number 一致（否则清空后 blur 又会把旧值写回去）
    emit('update:modelValue', undefined)
    return
  }
  const next = Number(value)
  if (Number.isNaN(next)) return
  emit('update:modelValue', next)
}

function handleBlur() {
  if (props.modelValue === '' || props.modelValue == null) {
    emit('change', undefined)
    return
  }
  let next = Number(props.modelValue)
  if (Number.isNaN(next)) {
    emit('change', undefined)
    return
  }
  if (props.min != null) next = Math.max(props.min, next)
  if (props.max != null) next = Math.min(props.max, next)
  if (props.precision != null) {
    const factor = 10 ** props.precision
    next = Math.round(next * factor) / factor
  }
  if (next !== props.modelValue) emit('update:modelValue', next)
  emit('change', next)
}
</script>
