<template>
  <div class="login-page">
    <!-- 左：品牌面板（深色舞台，窄屏收起） -->
    <aside class="brand-panel">
      <ParticleGrid :density="0.75" :link-distance="130" :opacity="0.8" />

      <div class="brand-head">
        <span class="brand-mark">H</span>
        <div class="brand-text">
          <span class="brand-name">Hify</span>
          <span class="brand-sub">Agent Platform</span>
        </div>
      </div>

      <div class="brand-body">
        <h2 class="brand-headline">
          内部 AI 应用<br />
          <ShinyText class="brand-shine" :speed="5">一站式工作台</ShinyText>
        </h2>
        <p class="brand-lead">
          接模型、建知识库、编工作流 —— 让每个团队都能交付自己的 LLM 应用。
        </p>

        <div class="brand-features">
          <div class="feature">
            <span class="feature-icon"><Workflow class="size-4" /></span>
            <div>
              <div class="feature-title">可视化工作流编排</div>
              <div class="feature-desc">拖拽节点，串联 LLM · 检索 · 条件分支</div>
            </div>
          </div>
          <div class="feature">
            <span class="feature-icon"><Library class="size-4" /></span>
            <div>
              <div class="feature-title">RAG 知识库问答</div>
              <div class="feature-desc">文档入库、向量检索、引用溯源</div>
            </div>
          </div>
          <div class="feature">
            <span class="feature-icon"><Cpu class="size-4" /></span>
            <div>
              <div class="feature-title">多模型统一接入</div>
              <div class="feature-desc">DeepSeek / 通义 / Moonshot，一套协议全接入</div>
            </div>
          </div>
        </div>
      </div>

      <div class="brand-foot">内部系统 · 仅限授权人员使用</div>
    </aside>

    <!-- 右：登录表单 -->
    <main class="form-panel">
      <div class="form-shell">
        <GradientBorder class="login-card">
        <div class="login-box">
          <div class="login-head">
            <h1 class="login-title">欢迎回来</h1>
            <p class="login-subtitle">登录你的工作台，开始构建 AI 应用</p>
          </div>

          <form class="login-form" @submit.prevent="handleLogin">
            <label class="field-label" for="login-username">用户名</label>
            <div class="field">
              <User class="field-icon" />
              <Input
                id="login-username"
                v-model="form.username"
                placeholder="请输入用户名"
                autocomplete="username"
                class="h-10 pl-9"
              />
            </div>

            <label class="field-label" for="login-password">密码</label>
            <div class="field">
              <Lock class="field-icon" />
              <Input
                id="login-password"
                v-model="form.password"
                :type="showPassword ? 'text' : 'password'"
                placeholder="请输入密码"
                autocomplete="current-password"
                class="h-10 pl-9 pr-10"
                @keyup.enter="handleLogin"
              />
              <button
                type="button"
                class="password-toggle"
                :aria-label="showPassword ? '隐藏密码' : '显示密码'"
                @click="showPassword = !showPassword"
              >
                <EyeOff v-if="showPassword" class="size-4" />
                <Eye v-else class="size-4" />
              </button>
            </div>

            <Button type="submit" size="lg" class="login-btn" :disabled="loading">
              <Loader2 v-if="loading" class="size-4 animate-spin" />
              登 录
            </Button>
          </form>

          <p class="login-hint">忘记密码？请联系管理员重置</p>
        </div>
        </GradientBorder>

        <div class="form-foot">hify v0.1.0 · 内部系统</div>
      </div>
    </main>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Cpu, Eye, EyeOff, Library, Loader2, Lock, User, Workflow } from '@lucide/vue'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { useUserStore } from '@/stores/user'
import { login } from '@/api/auth'
import { notifySuccess, notifyWarning } from '@/utils/notify'
import ParticleGrid from '@/components/fx/ParticleGrid.vue'
import ShinyText from '@/components/fx/ShinyText.vue'
import GradientBorder from '@/components/fx/GradientBorder.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const form = reactive({ username: '', password: '' })
const loading = ref(false)
const showPassword = ref(false)

async function handleLogin() {
  if (!form.username || !form.password) {
    notifyWarning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    const { token, user } = await login({ username: form.username, password: form.password })
    userStore.setLogin(token, user?.nickname ?? '')
    notifySuccess('登录成功')
    const redirect = (route.query.redirect as string) || '/'
    router.push(redirect)
  } catch {
    // 失败提示已由 request 拦截器统一处理
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  display: flex;
  min-height: 100%;
  background-color: var(--color-background);
}

/* ===================== 左：品牌面板 ===================== */
.brand-panel {
  position: relative;
  flex: 0 0 44%;
  max-width: 620px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: var(--space-8) var(--space-10);
  background-color: var(--color-bg-dark);
  overflow: hidden;
}

/* 细网格纹理，径向遮罩向边缘淡出 */
/* 粒子层位于网格之上、内容之下 */
.brand-panel::before {
  content: '';
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(255 255 255 / 0.05) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255 255 255 / 0.05) 1px, transparent 1px);
  background-size: 40px 40px;
  -webkit-mask-image: radial-gradient(ellipse 80% 70% at 50% 35%, #000 25%, transparent 75%);
  mask-image: radial-gradient(ellipse 80% 70% at 50% 35%, #000 25%, transparent 75%);
  pointer-events: none;
}

.brand-head {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  flex: none;
  border-radius: var(--radius-md);
  background-color: var(--color-violet-500);
  box-shadow: 0 0 0 1px rgba(255 255 255 / 0.12), 0 6px 16px -4px rgb(87 79 240 / 0.6);
  color: #fff;
  font-size: 16px;
  font-weight: 700;
  letter-spacing: -0.02em;
}

.brand-text {
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.brand-name {
  font-size: 16px;
  font-weight: 600;
  letter-spacing: -0.01em;
  color: var(--color-text-inverse);
  line-height: 1.1;
}

.brand-sub {
  font-size: 9px;
  font-weight: 500;
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: var(--sidebar-fg-muted);
}

.brand-body {
  position: relative;
  z-index: 1;
}

.brand-headline {
  margin: 0;
  font-size: 30px;
  font-weight: 600;
  line-height: 1.25;
  letter-spacing: -0.025em;
  color: var(--color-text-inverse);
}

/* 流光文字：高光带扫过第二行，基色保持白色 */
.brand-shine {
  --shiny-highlight: rgba(180, 177, 251, 0.95);
}

.brand-lead {
  max-width: 380px;
  margin: var(--space-3) 0 var(--space-10);
  font-size: 14px;
  line-height: 1.65;
  color: var(--sidebar-fg-muted);
}

.brand-features {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-6);
  border-top: 1px solid var(--sidebar-border);
}

.feature {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
  padding: var(--space-2-5) 0;
}

.feature-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  flex-shrink: 0;
  border-radius: var(--radius-md);
  background-color: rgba(255 255 255 / 0.06);
  border: 1px solid rgba(255 255 255 / 0.08);
  color: var(--color-violet-300);
}

.feature-title {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--color-text-inverse);
}

.feature-desc {
  margin-top: 1px;
  font-size: 12.5px;
  color: var(--sidebar-fg-muted);
}

.brand-foot {
  position: relative;
  z-index: 1;
  font-size: 12px;
  color: var(--sidebar-fg-muted);
}

/* ===================== 右：登录表单 ===================== */
.form-panel {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--space-10) var(--space-6);
}

.form-shell {
  width: 100%;
  max-width: 380px;
}

.login-card {
  box-shadow:
    0 1px 2px rgb(16 24 40 / 0.04),
    0 12px 32px -12px rgb(16 24 40 / 0.12);
}

.login-box {
  padding: var(--space-7) var(--space-6);
  animation: fade-up var(--duration-slower) var(--ease-out) both;
}

@keyframes fade-up {
  from {
    opacity: 0;
    transform: translateY(10px);
  }
}

.login-head {
  margin-bottom: var(--space-7);
}

.login-title {
  margin: 0;
  font-size: 24px;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--color-text-1);
}

.login-subtitle {
  margin: var(--space-1-5) 0 0;
  font-size: 13.5px;
  line-height: 1.6;
  color: var(--color-text-3);
}

.login-form {
  display: flex;
  flex-direction: column;
}

.field-label {
  margin-bottom: var(--space-1-5);
  font-size: 13px;
  font-weight: 500;
  color: var(--color-text-2);
}

.field-label + .field {
  margin-bottom: var(--space-4);
}

.field {
  position: relative;
  display: flex;
  align-items: center;
}

.field-icon {
  position: absolute;
  left: var(--space-3);
  z-index: 1;
  width: 16px;
  height: 16px;
  color: var(--color-text-4);
  pointer-events: none;
}

.password-toggle {
  position: absolute;
  right: var(--space-2);
  z-index: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  padding: 0;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--color-text-3);
  cursor: pointer;
}

.password-toggle:hover {
  background-color: var(--color-neutral-100);
  color: var(--color-text-2);
}

.login-btn {
  width: 100%;
  height: 40px;
  margin-top: var(--space-2);
  font-size: 14px;
}

.login-hint {
  margin: var(--space-6) 0 0;
  text-align: center;
  font-size: 12.5px;
  color: var(--color-text-3);
}

.form-foot {
  margin-top: var(--space-10);
  text-align: center;
  font-size: 12px;
  color: var(--color-text-4);
}

/* ===================== 响应式：窄屏收起品牌面板 ===================== */
@media (max-width: 960px) {
  .brand-panel {
    display: none;
  }
}
</style>
