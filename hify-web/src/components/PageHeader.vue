<template>
  <div class="page-header">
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
import { computed } from 'vue'
import { useRoute } from 'vue-router'

// 标题 / 描述默认取路由 meta，也可由页面通过 props 覆盖
const props = withDefaults(defineProps<{ title?: string; description?: string }>(), {
  title: '',
  description: '',
})

const route = useRoute()
const title = computed(() => props.title || String(route.meta.title ?? ''))
const description = computed(() => props.description || String(route.meta.description ?? ''))
</script>

<style scoped>
.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--spacing-gap);
  margin-bottom: var(--spacing-gap);
}

.page-header-title {
  margin: 0;
  font-size: var(--font-size-3xl); /* 24px */
  font-weight: var(--font-weight-semibold);
  letter-spacing: var(--tracking-tight);
  color: var(--color-text-1);
}

.page-header-desc {
  margin: 6px 0 0;
  font-size: var(--font-size-base);
  line-height: var(--leading-normal);
  color: var(--color-text-3);
}

.page-header-actions {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: var(--space-3);
}
</style>
