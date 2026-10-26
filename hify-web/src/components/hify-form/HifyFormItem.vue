<template>
  <div class="hify-form-item" :class="{ 'is-error': error }">
    <label v-if="label" class="hify-form-label" :style="{ width: resolvedLabelWidth }">
      <span v-if="isRequired" class="hify-form-required">*</span>{{ label }}
    </label>
    <div class="hify-form-control">
      <slot />
      <p v-if="error" class="hify-form-error">{{ error }}</p>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, inject, onMounted, onUnmounted, ref, watch } from 'vue'
import { HIFY_FORM_KEY, validateRules, type FormItemHandle } from './context'

interface Props {
  /** 字段标签；不传则不显示 label 列 */
  label?: string
  /** 对应 model 里的字段名，也是校验规则 key */
  prop?: string
  /** 覆盖表单级 label 宽度 */
  labelWidth?: string
}

const props = defineProps<Props>()

const form = inject(HIFY_FORM_KEY, null)
const error = ref('')

const resolvedLabelWidth = computed(() => props.labelWidth ?? form?.labelWidth ?? '100px')

const fieldRules = computed(() => {
  if (!props.prop || !form) return []
  return form.rules.value[props.prop] ?? []
})

const isRequired = computed(() => fieldRules.value.some((rule) => rule.required))

async function validate(): Promise<boolean> {
  if (!props.prop || !form) return true
  error.value = (await validateRules(fieldRules.value, form.model.value[props.prop])) ?? ''
  return !error.value
}

function clear() {
  error.value = ''
}

const handle: FormItemHandle = {
  get prop() {
    return props.prop ?? ''
  },
  validate,
  clear,
}

onMounted(() => {
  if (props.prop) form?.register(handle)
})

onUnmounted(() => {
  if (props.prop) form?.unregister(handle)
})

// 已提示过错误时，用户一改动就重新校验（和 element-plus 的体验一致）
watch(
  () => (props.prop && form ? form.model.value[props.prop] : undefined),
  () => {
    if (error.value) validate()
  },
)

defineExpose({ validate, clear })
</script>

<style scoped>
.hify-form-item {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
  margin-bottom: 18px;
}

.hify-form-label {
  flex-shrink: 0;
  padding-top: 7px;
  color: var(--color-text-2);
  font-size: var(--font-size-base);
  line-height: 1.4;
  text-align: right;
  word-break: break-word;
}

.hify-form-required {
  margin-right: 4px;
  color: var(--color-danger);
}

.hify-form-control {
  flex: 1;
  min-width: 0;
}

.hify-form-error {
  margin-top: 4px;
  color: var(--color-danger);
  font-size: 12px;
  line-height: 1.4;
}
</style>
