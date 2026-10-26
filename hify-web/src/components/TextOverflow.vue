<template>
  <Tooltip :open="open">
    <TooltipTrigger as-child>
      <span
        ref="spanRef"
        class="text-overflow"
        @mouseenter="onEnter"
        @mouseleave="onLeave"
      >{{ text }}</span>
    </TooltipTrigger>
    <TooltipContent side="top" align="start" class="max-w-80 break-all">
      {{ text }}
    </TooltipContent>
  </Tooltip>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'

/**
 * 长文本截断 + 悬停浮层：审计日志的参数 / 结果 / UA 等列用。
 * 只有真实溢出时才弹出（open 由 overflow 控制）。
 *
 * <p>用受控的 open 而不是按溢出与否切换两套结构：结构切换会把正在悬停的
 * span 整个换掉，tooltip 反而弹不出来。</p>
 */
defineProps<{
  text: string
}>()

const spanRef = ref<HTMLElement>()
const overflow = ref(false)
const open = ref(false)

function checkOverflow() {
  const el = spanRef.value
  overflow.value = !!el && el.scrollWidth > el.clientWidth + 1
  return overflow.value
}

function onEnter() {
  open.value = checkOverflow()
}

function onLeave() {
  open.value = false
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
