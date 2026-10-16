<template>
  <el-dialog
    v-model="visible"
    :title="title"
    :width="width"
    :close-on-click-modal="false"
    align-center
    @closed="reset"
  >
    <el-form
      ref="formRef"
      :model="model"
      :rules="rules"
      :label-width="labelWidth"
      @submit.prevent="handleSubmit"
    >
      <!-- 表单字段由父组件通过插槽提供，scope：{ model, isEdit } -->
      <slot :model="model" :is-edit="isEdit" />
    </el-form>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">确定</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts" generic="T extends Record<string, any> = Record<string, any>">
import { nextTick, ref } from 'vue'
import type { FormInstance, FormRules } from 'element-plus'

interface Props {
  /** 弹窗标题 */
  title: string
  /** 弹窗宽度 */
  width?: string | number
  /** 表单 label 宽度 */
  labelWidth?: string
  /** 表单校验规则 */
  rules?: FormRules
  /**
   * 提交回调：由父组件执行 API 调用（用回调 prop 而非 emit——
   * Vue 3 的 emit() 返回值恒为 undefined，拿不到父组件 Promise，
   * 失败时弹窗会被误关闭）。
   * 返回 Promise 时「确定」按钮自动管理 loading，
   * resolve 后自动关闭弹窗，reject 则保持打开。
   */
  onSubmit: (model: T) => Promise<void> | void
}

const props = withDefaults(defineProps<Props>(), {
  width: '480px',
  labelWidth: '100px',
  rules: () => ({}),
})

/** 控制显示隐藏（v-model） */
const visible = defineModel<boolean>({ default: false })

const formRef = ref<FormInstance>()
const model = ref<T>({} as T)
const isEdit = ref(false)
const submitting = ref(false)

function reset() {
  model.value = {} as T
  isEdit.value = false
  nextTick(() => formRef.value?.clearValidate())
}

/** 打开弹窗：传 data 为编辑模式，不传为新增模式 */
function open(data?: T) {
  reset()
  if (data) {
    model.value = { ...data }
    isEdit.value = true
  }
  visible.value = true
}

async function handleSubmit() {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
  } catch {
    return // 校验不通过
  }

  submitting.value = true
  try {
    await props.onSubmit(model.value)
    visible.value = false
  } catch {
    // 失败提示已由父组件 / request 拦截器处理，保持弹窗打开
  } finally {
    submitting.value = false
  }
}

defineExpose({ open })
</script>
