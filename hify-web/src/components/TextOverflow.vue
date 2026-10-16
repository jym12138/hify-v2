<template>
  <el-tooltip
    :content="text"
    placement="top-start"
    :show-after="200"
    :disabled="!overflow"
  >
    <span ref="spanRef" class="text-overflow" @mouseenter="checkOverflow">{{ text }}</span>
  </el-tooltip>
</template>

<script setup lang="ts">
import { ref } from 'vue'

/**
 * 长文本截断 + 悬停浮层：审计日志的参数 / 结果 / UA 等列用。
 * 只有真实溢出时才启用 tooltip（disabled 由 overflow 控制）。
 */
defineProps<{
  text: string
}>()

const spanRef = ref<HTMLElement>()
const overflow = ref(false)

function checkOverflow() {
  const el = spanRef.value
  overflow.value = !!el && el.scrollWidth > el.clientWidth + 1
}
</script>

<style scoped>
.text-overflow {
  display: inline-block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: bottom;
}
</style>
