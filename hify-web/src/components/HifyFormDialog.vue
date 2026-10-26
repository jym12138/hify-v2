<template>
  <Dialog :open="visible" @update:open="handleOpenChange">
    <DialogContent
      class="flex max-h-[calc(100vh-4rem)] flex-col overflow-hidden sm:max-w-none"
      :style="contentStyle"
      @interact-outside.prevent
    >
      <DialogHeader class="shrink-0">
        <DialogTitle>{{ title }}</DialogTitle>
        <DialogDescription class="sr-only">{{ title }}</DialogDescription>
      </DialogHeader>

      <form class="min-h-0 min-w-0 flex-1 overflow-y-auto pr-1" @submit.prevent="handleSubmit">
        <!-- 表单字段由父组件通过插槽提供，scope：{ model, isEdit } -->
        <slot :model="model" :is-edit="isEdit" />
      </form>

      <DialogFooter class="shrink-0">
        <Button type="button" variant="outline" @click="visible = false">取消</Button>
        <Button type="button" :disabled="submitting" @click="handleSubmit">
          <Loader2 v-if="submitting" class="size-4 animate-spin" />
          确定
        </Button>
      </DialogFooter>
    </DialogContent>
  </Dialog>
</template>

<script setup lang="ts" generic="T extends Record<string, any> = Record<string, any>">
import { computed, provide, ref, watch, type Ref } from 'vue'
import { Loader2 } from '@lucide/vue'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import {
  HIFY_FORM_KEY,
  type FormItemHandle,
  type FormRules,
  type HifyFormContext,
} from './hify-form/context'

interface Props {
  /** 弹窗标题 */
  title: string
  /** 弹窗宽度 */
  width?: string | number
  /** 表单 label 宽度 */
  labelWidth?: string
  /** 表单校验规则（字段 → 规则数组） */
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

const model = ref<T>({} as T)
const isEdit = ref(false)
const submitting = ref(false)
const items = new Set<FormItemHandle>()

const formContext: HifyFormContext = {
  model: model as unknown as Ref<Record<string, any>>,
  rules: computed(() => props.rules),
  labelWidth: props.labelWidth,
  register: (item) => items.add(item),
  unregister: (item) => items.delete(item),
}

provide(HIFY_FORM_KEY, formContext)

const contentStyle = computed(() => {
  const width = typeof props.width === 'number' ? `${props.width}px` : props.width
  return { width, maxWidth: width }
})

function reset() {
  model.value = {} as T
  isEdit.value = false
  for (const item of items) item.clear()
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

function handleOpenChange(next: boolean) {
  visible.value = next
}

// 关闭后重置，避免下次打开残留上一次的数据
watch(visible, (value) => {
  if (!value) reset()
})

async function handleSubmit() {
  if (submitting.value) return

  // 字段校验：按挂载顺序（≈ 视觉顺序）逐个校验，全部通过才提交
  const results = await Promise.all([...items].map((item) => item.validate()))
  if (results.includes(false)) return

  submitting.value = true
  try {
    await props.onSubmit(model.value as T)
    visible.value = false
  } catch {
    // 失败提示已由父组件 / request 拦截器处理，保持弹窗打开
  } finally {
    submitting.value = false
  }
}

defineExpose({ open })
</script>

<!-- 样式全部走 Tailwind 工具类：DialogContent 的根元素在 Portal 里，
     父组件的 scoped 属性传不进去，scoped 样式对它是失效的 -->

