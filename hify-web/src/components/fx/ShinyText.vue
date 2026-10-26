<template>
  <span ref="rootRef" class="shiny-text">
    <!-- 底层文字始终可见；高光层只在动效生效时叠上去 -->
    <span class="shiny-base"><slot /></span>
    <span v-if="running" class="shiny-layer" aria-hidden="true"><slot /></span>
  </span>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'

/**
 * 流光文字（Vue Bits · ShinyText 的等价实现，纯 CSS + rAF，无依赖）。
 *
 * 两层同文案：底层是正常字色，上层用 background-clip:text 把一条高光带
 * 裁到字形上，靠 background-position 从右扫到左。关闭动效时上层不渲染。
 */
const props = withDefaults(
  defineProps<{
    /** 一轮扫光的秒数 */
    speed?: number
    /** 暂停动画 */
    paused?: boolean
  }>(),
  { speed: 4, paused: false },
)

const rootRef = ref<HTMLElement>()
const progress = ref(0)
const running = ref(false)

let raf = 0
let last = 0
let elapsed = 0
let observer: IntersectionObserver | undefined

const reduceMotion =
  typeof window !== 'undefined' &&
  window.matchMedia('(prefers-reduced-motion: reduce)').matches

function tick(now: number) {
  if (!last) last = now
  elapsed += (now - last) / 1000
  last = now
  progress.value = Math.min(1, elapsed / props.speed)
  if (progress.value >= 1) {
    elapsed = 0
    progress.value = 0
  }
  raf = requestAnimationFrame(tick)
}

function start() {
  if (reduceMotion || props.paused) return
  stop()
  running.value = true
  raf = requestAnimationFrame(tick)
}

function stop() {
  cancelAnimationFrame(raf)
  raf = 0
  last = 0
  elapsed = 0
  running.value = false
}

watch(
  () => props.paused,
  (paused) => (paused ? stop() : start()),
)

onMounted(() => {
  start()
  // 元素不可见时停表，避免后台空转
  if (rootRef.value && 'IntersectionObserver' in window) {
    observer = new IntersectionObserver(([entry]) => {
      if (entry.isIntersecting) start()
      else stop()
    })
    observer.observe(rootRef.value)
  }
})

onBeforeUnmount(() => {
  stop()
  observer?.disconnect()
})
</script>

<style scoped>
.shiny-text {
  position: relative;
  display: inline-block;
  white-space: nowrap;
}

.shiny-base {
  display: inline-block;
}

.shiny-layer {
  position: absolute;
  inset: 0;
  pointer-events: none;
  white-space: nowrap;
  /* 高光带：一条窄的白色渐变在 300% 宽的画布上穿行 */
  background-image: linear-gradient(
    100deg,
    transparent 42%,
    var(--shiny-highlight, rgba(255, 255, 255, 0.92)) 50%,
    transparent 58%
  );
  background-size: 300% 100%;
  background-repeat: no-repeat;
  background-position: calc(100% - var(--shiny-progress, 0) * 300%) 0;
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}
</style>
