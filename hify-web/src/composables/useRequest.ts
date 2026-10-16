import { ref, type Ref } from 'vue'

export interface UseRequestOptions<T> {
  /** 初始化时是否立即执行 */
  immediate?: boolean
  /** 成功回调 */
  onSuccess?: (data: T) => void
  /** 失败回调 */
  onError?: (error: unknown) => void
}

export interface UseRequestReturn<T, Args extends unknown[]> {
  data: Ref<T | undefined>
  loading: Ref<boolean>
  error: Ref<unknown>
  execute: (...args: Args) => Promise<T | undefined>
}

/**
 * 请求状态管理：自动维护 loading / error / data 三态，省去页面里的 try-catch-finally。
 *
 * @example
 * const { data, loading, execute } = useRequest((id: number) => getUser(id))
 * await execute(1)
 */
export function useRequest<Args extends unknown[] = unknown[], T = unknown>(
  api: (...args: Args) => Promise<T>,
  options: UseRequestOptions<T> = {},
): UseRequestReturn<T, Args> {
  const { immediate = false, onSuccess, onError } = options

  // 泛型下 ref 会做 UnwrapRef，这里显式收窄为 Ref<T | undefined>
  const data = ref<T | undefined>(undefined) as Ref<T | undefined>
  const loading = ref(false)
  const error = ref<unknown>(null)

  async function execute(...args: Args): Promise<T | undefined> {
    loading.value = true
    error.value = null
    try {
      const result = await api(...args)
      data.value = result
      onSuccess?.(result)
      return result
    } catch (err) {
      error.value = err
      onError?.(err)
      return undefined
    } finally {
      loading.value = false
    }
  }

  if (immediate) {
    void (execute as () => Promise<T | undefined>)()
  }

  return { data, loading, error, execute }
}
