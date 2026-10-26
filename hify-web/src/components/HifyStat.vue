<template>
  <div class="hify-stat" :class="{ 'is-compact': compact }">
    <span class="hify-stat-label">
      <slot name="icon" />
      {{ label }}
    </span>
    <div class="hify-stat-value">
      <slot>{{ value }}</slot>
    </div>
    <span v-if="hint || $slots.hint" class="hify-stat-hint">
      <slot name="hint">{{ hint }}</slot>
    </span>
  </div>
</template>

<script setup lang="ts">
/**
 * 指标卡：标签 + 数值 + 一句说明。
 * 用于知识库概览、成本总览等「一组数字」的场景，替代原先塞在一张大卡里的分割线布局。
 */
withDefaults(
  defineProps<{
    label: string
    /** 纯文本数值（需要富文本时用默认插槽） */
    value?: string | number
    /** 数值下方的说明 */
    hint?: string
    /** 紧凑模式：单行标签 + 数值 */
    compact?: boolean
  }>(),
  { value: '', hint: '', compact: false },
)
</script>

<style scoped>
.hify-stat {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 16px var(--spacing-card);
  border: 1px solid var(--card-border);
  border-radius: var(--card-radius);
  background-color: var(--card-bg);
  box-shadow: var(--card-shadow);
}

.hify-stat-label {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  font-weight: 500;
  color: var(--color-text-3);
}

.hify-stat-label :deep(svg) {
  width: 14px;
  height: 14px;
  color: var(--color-text-4);
}

.hify-stat-value {
  font-size: 20px;
  font-weight: 600;
  line-height: 1.3;
  letter-spacing: -0.01em;
  color: var(--color-text-1);
}

.hify-stat-value :deep(.mono),
.hify-stat-value :deep(.mono-text) {
  font-family: var(--font-mono);
  font-variant-numeric: tabular-nums;
}

.hify-stat-hint {
  font-size: 12px;
  color: var(--color-text-4);
}

.is-compact {
  padding: 12px 16px;
}

.is-compact .hify-stat-value {
  font-size: 16px;
}
</style>
