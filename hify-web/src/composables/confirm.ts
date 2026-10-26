import { reactive } from 'vue'
import { AlertTriangle, CheckCircle2, Info, XCircle } from '@lucide/vue'

export type ConfirmType = 'success' | 'info' | 'warning' | 'error'

export interface ConfirmDialogOptions {
  title?: string
  message?: string
  confirmButtonText?: string
  cancelButtonText?: string
  type?: ConfirmType
}

interface ConfirmState {
  open: boolean
  title: string
  message: string
  confirmButtonText: string
  cancelButtonText: string
  type: ConfirmType
  icon: unknown
  resolve: ((value: boolean) => void) | null
}

export const confirmIcons = {
  success: CheckCircle2,
  info: Info,
  warning: AlertTriangle,
  error: XCircle,
} as const

/** 全局确认框状态（由 App.vue 里的 <GlobalConfirm /> 渲染） */
export const confirmState = reactive<ConfirmState>({
  open: false,
  title: '提示',
  message: '',
  confirmButtonText: '确定',
  cancelButtonText: '取消',
  type: 'warning',
  icon: confirmIcons.warning,
  resolve: null,
})

/**
 * 命令式确认框：返回 Promise<boolean>，true = 确定，false = 取消/关闭。
 * 用法：`if (!(await openConfirm({ message: '确认删除？' }))) return`
 */
export function openConfirm(options: ConfirmDialogOptions = {}): Promise<boolean> {
  // 上一个还没关闭：先按取消处理，避免 Promise 悬挂
  confirmState.resolve?.(false)

  confirmState.title = options.title ?? '提示'
  confirmState.message = options.message ?? ''
  confirmState.confirmButtonText = options.confirmButtonText ?? '确定'
  confirmState.cancelButtonText = options.cancelButtonText ?? '取消'
  confirmState.type = options.type ?? 'warning'
  confirmState.icon = confirmIcons[confirmState.type]
  confirmState.open = true

  return new Promise<boolean>((resolve) => {
    confirmState.resolve = resolve
  })
}

export function resolveConfirm(value: boolean) {
  confirmState.open = false
  const pending = confirmState.resolve
  confirmState.resolve = null
  pending?.(value)
}
