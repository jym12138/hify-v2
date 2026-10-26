import type { InjectionKey, Ref } from 'vue'

/**
 * HifyFormDialog 用的轻量校验规则。
 * 只覆盖项目里实际用到的子集（required / pattern / min / max / validator），
 * 目的是替换 element-plus 的 FormRules，而不是复刻 async-validator。
 */
export interface FormRule {
  required?: boolean
  message?: string
  pattern?: RegExp
  /** 内置格式校验（目前只用到 email） */
  type?: 'email'
  /** 数字按数值比较；字符串 / 数组按长度比较 */
  min?: number
  max?: number
  trigger?: string | string[]
  validator?: (
    rule: FormRule,
    value: any,
    callback: (error?: Error | string) => void,
  ) => void | Promise<unknown>
}

export type FormRules = Record<string, FormRule[]>

export interface FormItemHandle {
  prop: string
  validate: () => Promise<boolean>
  clear: () => void
}

export interface HifyFormContext {
  model: Ref<Record<string, any>>
  rules: Ref<FormRules>
  labelWidth: string
  register: (item: FormItemHandle) => void
  unregister: (item: FormItemHandle) => void
}

export const HIFY_FORM_KEY: InjectionKey<HifyFormContext> = Symbol('hify-form')

export function isEmptyValue(value: unknown): boolean {
  if (value === undefined || value === null) return true
  if (typeof value === 'string') return value.trim() === ''
  if (Array.isArray(value)) return value.length === 0
  return false
}

function checkRule(rule: FormRule, value: unknown): Promise<string | null> {
  if (rule.required && isEmptyValue(value)) {
    return Promise.resolve(rule.message ?? '此项为必填项')
  }
  // 非必填且为空：跳过后续校验
  if (isEmptyValue(value)) return Promise.resolve(null)

  if (rule.pattern && typeof value === 'string' && !rule.pattern.test(value)) {
    return Promise.resolve(rule.message ?? '格式不正确')
  }

  if (rule.type === 'email' && typeof value === 'string' && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)) {
    return Promise.resolve(rule.message ?? '邮箱格式不正确')
  }

  if (rule.min !== undefined || rule.max !== undefined) {
    const size =
      typeof value === 'number'
        ? value
        : typeof value === 'string' || Array.isArray(value)
          ? value.length
          : Number(value)
    if (typeof size === 'number' && !Number.isNaN(size)) {
      if (rule.min !== undefined && size < rule.min) {
        return Promise.resolve(rule.message ?? `不能小于 ${rule.min}`)
      }
      if (rule.max !== undefined && size > rule.max) {
        return Promise.resolve(rule.message ?? `不能大于 ${rule.max}`)
      }
    }
  }

  const validator = rule.validator
  if (validator) {
    return new Promise<string | null>((resolve) => {
      let settled = false
      const done = (error?: Error | string) => {
        if (settled) return
        settled = true
        if (error === undefined) return resolve(null)
        resolve(typeof error === 'string' ? error : error.message)
      }
      try {
        const result = validator(rule, value, done)
        // 兼容返回 Promise 的异步校验器
        if (result instanceof Promise) {
          result.then(() => done(), (error) => done(error instanceof Error ? error : String(error)))
        }
      } catch (error) {
        done(error instanceof Error ? error : String(error))
      }
    })
  }

  return Promise.resolve(null)
}

/** 依次跑完字段的所有规则，返回第一条错误信息（null = 通过） */
export async function validateRules(rules: FormRule[], value: unknown): Promise<string | null> {
  for (const rule of rules) {
    const error = await checkRule(rule, value)
    if (error) return error
  }
  return null
}
