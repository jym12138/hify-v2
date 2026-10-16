import { ElMessage } from 'element-plus'

export interface NotifyOptions {
  /** 显示时长 ms，默认 2500 */
  duration?: number
  /** 距离顶部偏移 px，默认 16 */
  offset?: number
  /** 是否显示关闭按钮，默认 false */
  showClose?: boolean
}

/** 统一默认配置：duration + 样式 */
const DEFAULTS = { duration: 2500, offset: 16, showClose: false } as const

function notify(message: string, type: 'success' | 'warning' | 'error', options?: NotifyOptions) {
  const { duration, offset, showClose } = { ...DEFAULTS, ...options }
  return ElMessage({
    message,
    type,
    duration,
    offset,
    showClose,
    grouping: true, // 同类消息合并，避免连发刷屏
  })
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
