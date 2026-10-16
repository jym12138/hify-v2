import axios from 'axios'
import type { AxiosInstance } from 'axios'
import { ElMessage } from 'element-plus'
import type { Result } from '@/types'

const TOKEN_KEY = 'hify_token'

// 统一 axios 实例：baseURL 为 /api（Vite dev 代理到后端 8080）
const service: AxiosInstance = axios.create({
  baseURL: '/api',
  timeout: 30000,
})

// 请求拦截：附加 sa-token 凭证
service.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) {
    config.headers.set('satoken', token)
  }
  return config
})

// 响应拦截：自动解包 Result<T> —— code === 200 直接返回 data，否则提示并 reject
service.interceptors.response.use(
  (response): any => {
    const res = response.data as Result<unknown>
    if (res.code === 200) {
      return res.data
    }
    // 登录失效（token 过期/无效）：清除本地凭证并跳转登录页
    if (res.code === 1002) {
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem('hify_username')
      if (window.location.pathname !== '/login') {
        window.location.href = '/login'
      }
      return Promise.reject(new Error(res.message || '未登录或登录已失效'))
    }
    ElMessage.error(res.message || '请求失败')
    return Promise.reject(new Error(res.message || '请求失败'))
  },
  (error) => {
    const msg = error?.response?.data?.message || error.message || '网络错误'
    ElMessage.error(msg)
    return Promise.reject(error)
  },
)

/** GET 请求，返回解包后的 data */
export function get<T = unknown>(url: string, params?: object): Promise<T> {
  return service.get(url, { params }) as unknown as Promise<T>
}

/** POST 请求，返回解包后的 data */
export function post<T = unknown>(url: string, data?: unknown): Promise<T> {
  return service.post(url, data) as unknown as Promise<T>
}

/** PUT 请求，返回解包后的 data */
export function put<T = unknown>(url: string, data?: unknown): Promise<T> {
  return service.put(url, data) as unknown as Promise<T>
}

/** DELETE 请求，返回解包后的 data（query 参数） */
export function del<T = unknown>(url: string, params?: object): Promise<T> {
  return service.delete(url, { params }) as unknown as Promise<T>
}

/**
 * 上传文件（multipart/form-data），返回解包后的 data。
 *
 * <p>刻意不设置 Content-Type：交给 axios 依据 FormData 自动附带 boundary，
 * 手写 'multipart/form-data' 会丢 boundary 导致后端解析失败。</p>
 *
 * @param onProgress 上传进度回调（0-100，浏览器能算出总大小时才会回调）
 */
export function upload<T = unknown>(
  url: string,
  formData: FormData,
  onProgress?: (percent: number) => void,
): Promise<T> {
  return service.post(url, formData, {
    // 文件上传 + 后端落盘耗时远高于普通接口，放宽超时（默认 30s）
    timeout: 120000,
    onUploadProgress: (e) => {
      if (onProgress && e.total) {
        onProgress(Math.min(100, Math.round((e.loaded / e.total) * 100)))
      }
    },
  }) as unknown as Promise<T>
}
