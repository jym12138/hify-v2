import type { DeepReadonly, InjectionKey, Ref, Slot } from 'vue'
import { inject, onBeforeUnmount, provide, shallowRef, watch } from 'vue'

/**
 * 页面头部上下文。
 *
 * 布局（App.vue）在内容区顶部渲染一条「页头」，标题 / 描述 / 操作按钮
 * 由当前页面的 <PageHeader> 通过这个上下文登记。业务页不用改结构——
 * 只要还用 <PageHeader>，头部就自动收进页头，页面主体只剩面板本身。
 */
export interface PageHeaderState {
  title: Ref<string>
  description: Ref<string>
  actions: Ref<Slot | undefined>
  /** 页面自带返回入口时隐藏页头的返回链接 */
  hideBack: Ref<boolean>
}

export const PAGE_HEADER_KEY: InjectionKey<DeepReadonly<PageHeaderState>> = Symbol('hify-page-header')

/** 布局侧调用：创建并 provide 页头状态 */
export function usePageHeaderProvider() {
  const state: PageHeaderState = {
    title: shallowRef(''),
    description: shallowRef(''),
    actions: shallowRef<Slot | undefined>(),
    hideBack: shallowRef(false),
  }

  // 注意：不能传 computed —— computed 是只读的，页面侧回写会抛
  // "Cannot set properties of undefined"。直接 provide 可变对象，
  // 只读由类型约束（DeepReadonly）保证。
  provide(PAGE_HEADER_KEY, state as unknown as DeepReadonly<PageHeaderState>)

  return state
}

/** 页面侧调用：把标题 / 描述 / 操作插槽登记到页头；卸载时清空 */
export function usePageHeader(source: {
  title: Readonly<Ref<string>>
  description: Readonly<Ref<string>>
  actions: Readonly<Ref<Slot | undefined>>
  hideBack: Readonly<Ref<boolean>>
}): void {
  const state = inject(PAGE_HEADER_KEY, null)
  if (!state) return

  const target = state as unknown as PageHeaderState

  watch(
    () =>
      [source.title.value, source.description.value, source.actions.value, source.hideBack.value] as const,
    ([title, description, actions, hideBack]) => {
      target.title.value = title
      target.description.value = description
      target.actions.value = actions
      target.hideBack.value = hideBack
    },
    { immediate: true },
  )

  // 切页时上一个页面的按钮不能残留
  onBeforeUnmount(() => {
    target.title.value = ''
    target.description.value = ''
    target.actions.value = undefined
    target.hideBack.value = false
  })
}
