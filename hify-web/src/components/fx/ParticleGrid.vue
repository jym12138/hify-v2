<template>
  <canvas ref="canvasRef" class="particle-grid" :style="{ opacity }" aria-hidden="true" />
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'

/**
 * 粒子网格背景（Vue Bits · Particles 的轻量等价实现）。
 *
 * 一堆浮动的微光点，靠近的光点之间连细线，鼠标附近点亮。
 * 用在登录页品牌面板这类深色舞台；离开视口或隐藏页面即停。
 */
const props = withDefaults(
  defineProps<{
    /** 点密度（每 10000px² 的点数） */
    density?: number
    /** 连线距离（px） */
    linkDistance?: number
    /** 点的颜色 */
    color?: string
    opacity?: number
    speed?: number
  }>(),
  {
    density: 0.9,
    linkDistance: 120,
    color: 'rgba(255,255,255,0.55)',
    opacity: 0.9,
    speed: 0.22,
  },
)

interface Dot {
  x: number
  y: number
  vx: number
  vy: number
  r: number
}

const canvasRef = ref<HTMLCanvasElement>()
let ctx: CanvasRenderingContext2D | null = null
let dots: Dot[] = []
let raf = 0
let width = 0
let height = 0
let running = false
let observer: IntersectionObserver | undefined
let resizeObserver: ResizeObserver | undefined
const pointer = { x: -9999, y: -9999 }

const reduceMotion =
  typeof window !== 'undefined' &&
  window.matchMedia('(prefers-reduced-motion: reduce)').matches

function seed() {
  const count = Math.max(18, Math.round((width * height) / 10000 * props.density))
  dots = Array.from({ length: count }, () => ({
    x: Math.random() * width,
    y: Math.random() * height,
    vx: (Math.random() - 0.5) * props.speed,
    vy: (Math.random() - 0.5) * props.speed,
    r: Math.random() * 1.4 + 0.6,
  }))
}

function resize() {
  const canvas = canvasRef.value
  if (!canvas || !ctx) return
  const dpr = Math.min(window.devicePixelRatio || 1, 2)
  const rect = canvas.getBoundingClientRect()
  width = rect.width
  height = rect.height
  canvas.width = Math.round(width * dpr)
  canvas.height = Math.round(height * dpr)
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
  seed()
  draw()
}

function draw() {
  if (!ctx) return
  ctx.clearRect(0, 0, width, height)

  for (const d of dots) {
    if (!reduceMotion) {
      d.x += d.vx
      d.y += d.vy
      if (d.x < 0 || d.x > width) d.vx *= -1
      if (d.y < 0 || d.y > height) d.vy *= -1
    }

    // 鼠标 140px 内轻微吸附，靠近的光点变亮
    const dxm = d.x - pointer.x
    const dym = d.y - pointer.y
    const near = Math.hypot(dxm, dym) < 140

    ctx.beginPath()
    ctx.arc(d.x, d.y, near ? d.r * 1.8 : d.r, 0, Math.PI * 2)
    ctx.fillStyle = near ? 'rgba(255,255,255,0.9)' : props.color
    ctx.fill()
  }

  // 近邻连线
  for (let i = 0; i < dots.length; i++) {
    for (let j = i + 1; j < dots.length; j++) {
      const a = dots[i]
      const b = dots[j]
      const dist = Math.hypot(a.x - b.x, a.y - b.y)
      if (dist > props.linkDistance) continue
      ctx.beginPath()
      ctx.moveTo(a.x, a.y)
      ctx.lineTo(b.x, b.y)
      ctx.strokeStyle = `rgba(180,177,251,${(1 - dist / props.linkDistance) * 0.22})`
      ctx.lineWidth = 1
      ctx.stroke()
    }
  }

  if (running) raf = requestAnimationFrame(draw)
}

function start() {
  if (running) return
  running = true
  if (reduceMotion) {
    draw()
    running = false
    return
  }
  raf = requestAnimationFrame(draw)
}

function stop() {
  running = false
  cancelAnimationFrame(raf)
}

function onPointerMove(e: PointerEvent) {
  const rect = canvasRef.value?.getBoundingClientRect()
  if (!rect) return
  pointer.x = e.clientX - rect.left
  pointer.y = e.clientY - rect.top
}

function onPointerLeave() {
  pointer.x = -9999
  pointer.y = -9999
}

onMounted(() => {
  const canvas = canvasRef.value
  if (!canvas) return
  ctx = canvas.getContext('2d')
  if (!ctx) return

  resize()
  start()

  resizeObserver = new ResizeObserver(resize)
  resizeObserver.observe(canvas)

  const stage = canvas.parentElement
  stage?.addEventListener('pointermove', onPointerMove)
  stage?.addEventListener('pointerleave', onPointerLeave)

  if ('IntersectionObserver' in window) {
    observer = new IntersectionObserver(([entry]) => {
      if (entry.isIntersecting) start()
      else stop()
    })
    observer.observe(canvas)
  }

  onBeforeUnmount(() => {
    stage?.removeEventListener('pointermove', onPointerMove)
    stage?.removeEventListener('pointerleave', onPointerLeave)
  })
})

onBeforeUnmount(() => {
  stop()
  observer?.disconnect()
  resizeObserver?.disconnect()
})
</script>

<style scoped>
.particle-grid {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  pointer-events: none;
}
</style>
