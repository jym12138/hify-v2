<template>
  <!-- 内容已由 utils/markdown 经 markdown-it 渲染 + DOMPurify 消毒，可安全 v-html -->
  <div class="md-body" v-html="html" @click="onClick" />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { renderMarkdown } from '@/utils/markdown'

const props = defineProps<{
  content: string
  /** RAG 引用编号白名单：回答里的 [n] 仅当 n 在此列表内才渲染为可点击角标 */
  citeIndexes?: number[]
}>()

const emit = defineEmits<{ (e: 'cite', index: number): void }>()

const html = computed(() => renderMarkdown(props.content, props.citeIndexes))

/** 事件委托：正文里的角标点击统一冒泡到容器 */
function onClick(event: MouseEvent) {
  const ref = (event.target as HTMLElement | null)?.dataset?.ref
  if (ref) emit('cite', Number(ref))
}
</script>

<style scoped>
/* 气泡继承的 pre-wrap 会把 markdown 自身的换行翻倍，这里恢复正常排版 */
.md-body {
  white-space: normal;
  line-height: 1.7;
  word-break: break-word;
}

.md-body :deep(> :first-child) {
  margin-top: 0;
}

.md-body :deep(> :last-child) {
  margin-bottom: 0;
}

.md-body :deep(p) {
  margin: 0 0 var(--space-2);
}

.md-body :deep(h1),
.md-body :deep(h2),
.md-body :deep(h3),
.md-body :deep(h4),
.md-body :deep(h5),
.md-body :deep(h6) {
  margin: var(--space-4) 0 var(--space-2);
  font-weight: var(--font-weight-semibold);
  line-height: var(--leading-tight);
  color: var(--color-text-1);
}

.md-body :deep(h1) {
  font-size: var(--font-size-xl);
}

.md-body :deep(h2) {
  font-size: var(--font-size-lg);
}

.md-body :deep(h3),
.md-body :deep(h4),
.md-body :deep(h5),
.md-body :deep(h6) {
  font-size: var(--font-size-base);
}

.md-body :deep(ul),
.md-body :deep(ol) {
  margin: 0 0 var(--space-2);
  padding-left: var(--space-5, 20px);
}

.md-body :deep(li) {
  margin: 2px 0;
}

.md-body :deep(li > p) {
  margin: 0;
}

.md-body :deep(a) {
  color: var(--color-primary);
  text-decoration: none;
}

.md-body :deep(a:hover) {
  text-decoration: underline;
}

.md-body :deep(strong) {
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-1);
}

.md-body :deep(em) {
  font-style: italic;
}

/* RAG 引用角标（由 utils/markdown 的 linkCitations 注入，data-ref 为引用编号） */
.md-body :deep(.cite-ref) {
  margin: 0 1px;
  padding: 0 3px;
  border-radius: var(--radius-xs, 4px);
  background: var(--color-primary-subtle);
  color: var(--color-primary-subtle-foreground);
  font-size: 0.75em;
  font-weight: var(--font-weight-semibold);
  cursor: pointer;
  vertical-align: super;
  line-height: 1;
}

.md-body :deep(.cite-ref:hover) {
  background: var(--color-primary-border);
}

/* 行内代码 */
.md-body :deep(code) {
  padding: 1px 5px;
  border-radius: var(--radius-xs, 4px);
  background: var(--color-muted);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 0.9em;
}

/* 代码块 */
.md-body :deep(pre) {
  margin: 0 0 var(--space-2);
  padding: var(--space-3);
  border-radius: var(--radius-md);
  background: var(--color-bg-secondary);
  overflow-x: auto;
}

.md-body :deep(pre code) {
  padding: 0;
  background: none;
  font-size: var(--font-size-sm);
  line-height: 1.6;
}

.md-body :deep(blockquote) {
  margin: 0 0 var(--space-2);
  padding: var(--space-1) var(--space-3);
  border-left: 3px solid var(--color-border-strong);
  color: var(--color-text-3);
}

.md-body :deep(hr) {
  margin: var(--space-3) 0;
  border: none;
  border-top: 1px solid var(--color-border);
}

.md-body :deep(table) {
  margin: 0 0 var(--space-2);
  border-collapse: collapse;
  font-size: var(--font-size-sm);
  display: block;
  max-width: 100%;
  overflow-x: auto;
}

.md-body :deep(th),
.md-body :deep(td) {
  padding: 6px 10px;
  border: 1px solid var(--color-border);
  text-align: left;
}

.md-body :deep(th) {
  background: var(--color-bg-secondary);
  font-weight: var(--font-weight-semibold);
}
</style>
