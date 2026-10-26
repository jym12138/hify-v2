<template>
  <!--
    页头本体不在页面里渲染：标题 / 描述 / 操作按钮登记到布局顶部的页头，
    这样所有业务页自动获得一致的「外壳页头」，页面主体只剩面板。
    未处于布局中（如独立预览）时，退回为页内渲染。
  -->
  <div v-if="!hasProvider" class="page-header">
    <div class="page-header-text">
      <h1 class="page-header-title">{{ title }}</h1>
      <p v-if="description" class="page-header-desc">{{ description }}</p>
    </div>
    <div v-if="$slots.actions" class="page-header-actions">
      <slot name="actions" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, inject, useSlots, type Slot } from 'vue'
import { useRoute } from 'vue-router'
import { PAGE_HEADER_KEY, usePageHeader } from '@/composables/usePageHeader'

// 标题 / 描述默认取路由 meta，也可由页面通过 props 覆盖
const props = withDefaults(
  defineProps<{
    title?: string
    description?: string
    /**
     * 是否隐藏页头的「返回上级」链接。
     * 工作流画布这类自带面包屑 / 返回按钮的页面会置 true，避免出现两个返回入口。
     */
    hideBack?: boolean
  }>(),
  { title: '', description: '', hideBack: false },
)

const route = useRoute()
const slots = useSlots()

const title = computed(() => props.title || String(route.meta.title ?? ''))
const description = computed(() => props.description || String(route.meta.description ?? ''))
// 操作插槽是函数式 Slot；没有按钮时传 undefined，页头不渲染右侧区域
const actions = computed<Slot | undefined>(() => (slots.actions ? slots.actions : undefined))

const hasProvider = inject(PAGE_HEADER_KEY, null) !== null
usePageHeader({ title, description, actions, hideBack: computed(() => props.hideBack) })
</script>

<style scoped>
.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--spacing-gap);
  margin-bottom: var(--space-5);
}

.page-header-title {
  margin: 0;
  font-size: 20px;
  font-weight: 600;
  letter-spacing: -0.015em;
  line-height: 1.3;
  color: var(--color-text-1);
}

.page-header-desc {
  margin: 4px 0 0;
  font-size: 13px;
  line-height: 1.55;
  color: var(--color-text-3);
}

.page-header-actions {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: var(--space-3);
}
</style>
