<template>
  <div class="gb-wrap" :class="[`gb-${shape}`, { 'is-active': active }]">
    <!-- 流光边框：@property 注册角度的锥形渐变，绕卡片匀速自转，只在 1px 边缘可见 -->
    <span v-if="active" class="gb-spin" aria-hidden="true" />
    <div class="gb-inner" :class="innerClass">
      <slot />
    </div>
  </div>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{
    /** 是否显示流光（登录卡片、运行中的工作流节点等） */
    active?: boolean
    /** 圆角形态 */
    shape?: 'card' | 'pill'
    /** 内容区附加类 */
    innerClass?: string
  }>(),
  { active: true, shape: 'card', innerClass: '' },
)
</script>

<style scoped>
.gb-wrap {
  position: relative;
  isolation: isolate;
  border-radius: var(--radius-xl);
  padding: 1px;
  overflow: hidden;
  /* overflow:hidden 会让圆角上的 1px 边缘在部分浏览器里发灰，补一层底色保证描边连续 */
  background-color: var(--color-border);
}

.gb-pill {
  border-radius: var(--radius-full);
}

.gb-inner {
  position: relative;
  z-index: 1;
  height: 100%;
  border-radius: calc(var(--radius-xl) - 1px);
  background-color: var(--card-bg);
}

.gb-pill .gb-inner {
  border-radius: var(--radius-full);
}

/*
 * CSS 变量默认不是可插值类型，必须用 @property 注册成 <angle>，
 * 浏览器才会对渐变角度做逐帧补间，否则 transform 转了但渐变图案不动。
 */
@property --gb-angle {
  syntax: '<angle>';
  inherits: false;
  initial-value: 0deg;
}

.gb-spin {
  position: absolute;
  inset: 0;
  z-index: 0;
  background: conic-gradient(
    from var(--gb-angle),
    transparent 0deg,
    transparent 220deg,
    var(--color-violet-400) 285deg,
    var(--color-mint-300) 315deg,
    transparent 360deg
  );
  animation: gb-rotate 4s linear infinite;
}

@keyframes gb-rotate {
  to {
    --gb-angle: 360deg;
  }
}

/* 关闭动效：停在某个角度，静态显示一段柔和的渐变描边 */
@media (prefers-reduced-motion: reduce) {
  .gb-spin {
    animation: none;
    --gb-angle: 200deg;
  }
}
</style>
