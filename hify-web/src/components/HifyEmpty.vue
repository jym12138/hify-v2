<template>
  <div class="hify-empty">
    <span class="hify-empty-icon">
      <Inbox />
    </span>
    <p class="hify-empty-text">
      <slot>{{ description }}</slot>
    </p>
  </div>
</template>

<script setup lang="ts">
import { Inbox } from '@lucide/vue'

withDefaults(defineProps<{ description?: string }>(), {
  description: '暂无数据',
})
</script>

<style scoped>
.hify-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--space-2-5);
  padding: var(--space-10) var(--space-4);
  color: var(--color-text-3);
}

/* 图标放在圆形容器里，弱化线条重量，留给文字 */
.hify-empty-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border-radius: var(--radius-full);
  background-color: var(--color-neutral-100);
  color: var(--color-text-4);
}

.hify-empty-icon :deep(svg) {
  width: 18px;
  height: 18px;
  stroke-width: 1.5;
}

.hify-empty-text {
  margin: 0;
  font-size: 13px;
  color: var(--color-text-3);
}
</style>
