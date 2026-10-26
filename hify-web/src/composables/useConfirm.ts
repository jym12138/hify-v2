import { openConfirm } from '@/composables/confirm'
import { notifySuccess } from '@/utils/notify'

export interface ConfirmOptions {
  /** 确认框内容 */
  message?: string
  /** 确认框标题 */
  title?: string
  /** 确认按钮文案 */
  confirmButtonText?: string
  /** 取消按钮文案 */
  cancelButtonText?: string
  /** 图标类型 */
  type?: 'success' | 'info' | 'warning' | 'error'
  /** 成功后提示文案 */
  successText?: string
}

/**
 * 删除确认：一行完成「确认框 → 调接口 → 成功提示」全流程。
 * 返回一个异步函数（Promise<boolean>，true=确认并成功，false=取消或失败）。
 *
 * @example
 * const onDelete = (row: User) =>
 *   useConfirm(() => delUser(row.id), { message: `确认删除用户「${row.name}」？` })()
 */
export function useConfirm(api: () => Promise<unknown>, options: ConfirmOptions = {}) {
  const {
    message = '确认删除该数据？此操作不可恢复',
    title = '提示',
    confirmButtonText = '删除',
    cancelButtonText = '取消',
    type = 'warning',
    successText = '删除成功',
  } = options

  return async (): Promise<boolean> => {
    const confirmed = await openConfirm({
      message,
      title,
      confirmButtonText,
      cancelButtonText,
      type,
    })
    if (!confirmed) return false // 用户取消

    try {
      await api()
    } catch {
      return false // 失败提示已由 request 拦截器统一处理
    }

    notifySuccess(successText)
    return true
  }
}
