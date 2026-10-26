import { toast } from 'vue-sonner'

export interface NotifyOptions {
  /** 显示时长 ms，默认 2500 */
  duration?: number
  /** 距离顶部偏移 px，默认 16（由 <Toaster> 统一控制，单条消息不生效） */
  offset?: number
  /** 是否显示关闭按钮，默认 false */
  showClose?: boolean
}

/** 统一默认配置 */
const DEFAULTS = { duration: 2500, offset: 16, showClose: false } as const

function notify(message: string, type: 'success' | 'warning' | 'error', options?: NotifyOptions) {
  const { duration, showClose } = { ...DEFAULTS, ...options }
  const opts = { duration, closeButton: showClose }

  if (type === 'success') return toast.success(message, opts)
  if (type === 'warning') return toast.warning(message, opts)
  return toast.error(message, opts)
}

/** 成功提示 */
export function notifySuccess(message: string, options?: NotifyOptions) {
  return notify(message, 'success', options)
}

/** 错误提示 */
export function notifyError(message: string, options?: NotifyOptions) {
  return notify(message, 'error', options)
}

/** 警告提示 */
export function notifyWarning(message: string, options?: NotifyOptions) {
  return notify(message, 'warning', options)
}
