<template>
  <div class="login-page">
    <!-- 左：品牌面板（深色舞台，窄屏收起） -->
    <aside class="brand-panel">
      <!-- 紫青光晕 + 网格纹理（纯 CSS 装饰层） -->
      <div class="glow glow-violet" aria-hidden="true"></div>
      <div class="glow glow-mint" aria-hidden="true"></div>

      <!-- 顶部 Logo：与主界面侧边栏同款渐变字 -->
      <div class="brand-head">
        <span class="brand-name">Hify</span>
        <span class="brand-sub">AI Agent Platform</span>
      </div>

      <!-- 中部：产品能力 -->
      <div class="brand-features">
        <div class="feature">
          <span class="feature-icon is-violet"><el-icon><Share /></el-icon></span>
          <div>
            <div class="feature-title">可视化工作流编排</div>
            <div class="feature-desc">拖拽节点，串联 LLM · 检索 · 条件分支</div>
          </div>
        </div>
        <div class="feature">
          <span class="feature-icon is-mint"><el-icon><Collection /></el-icon></span>
          <div>
            <div class="feature-title">RAG 知识库问答</div>
            <div class="feature-desc">文档入库、向量检索、引用溯源</div>
          </div>
        </div>
        <div class="feature">
          <span class="feature-icon is-cyan"><el-icon><Cpu /></el-icon></span>
          <div>
            <div class="feature-title">多模型统一接入</div>
            <div class="feature-desc">DeepSeek / 通义 / Moonshot，一套协议全接入</div>
          </div>
        </div>
      </div>

      <!-- 底部版权 -->
      <div class="brand-foot">内部系统 · 仅限授权人员使用</div>
    </aside>

    <!-- 右：登录表单 -->
    <main class="form-panel">
      <div class="login-box">
        <h1 class="login-title">欢迎回来 👋</h1>
        <p class="login-subtitle">登录你的工作台，开始构建 AI 应用</p>

        <el-form :model="form" label-width="0" size="large" @submit.prevent>
          <el-form-item>
            <el-input
              v-model="form.username"
              placeholder="用户名"
              :prefix-icon="User"
              clearable
            />
          </el-form-item>
          <el-form-item>
            <el-input
              v-model="form.password"
              type="password"
              placeholder="密码"
              :prefix-icon="Lock"
              show-password
              @keyup.enter="handleLogin"
            />
          </el-form-item>
          <el-button
            type="primary"
            size="large"
            class="login-btn"
            :loading="loading"
            @click="handleLogin"
          >
            登 录
          </el-button>
        </el-form>

        <p class="login-hint">忘记密码？请联系管理员重置</p>
      </div>

      <div class="form-foot">hify v0.1.0</div>
    </main>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock, Share, Collection, Cpu } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { login } from '@/api/auth'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const form = reactive({ username: '', password: '' })
const loading = ref(false)

async function handleLogin() {
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    const { token, user } = await login({ username: form.username, password: form.password })
    userStore.setLogin(token, user?.nickname ?? '')
    ElMessage.success('登录成功')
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
  height: 100%;
  display: flex;
}

/* ===================== 左：品牌面板 ===================== */
.brand-panel {
  position: relative;
  flex: 0 0 55%;
  max-width: 720px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: var(--space-10) var(--space-12);
  background-color: var(--color-bg-dark);
  overflow: hidden;
}

/* 细网格纹理，径向遮罩向边缘淡出 */
.brand-panel::before {
  content: '';
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(255 255 255 / 0.045) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255 255 255 / 0.045) 1px, transparent 1px);
  background-size: 44px 44px;
  -webkit-mask-image: radial-gradient(ellipse 85% 75% at 50% 40%, #000 30%, transparent 78%);
  mask-image: radial-gradient(ellipse 85% 75% at 50% 40%, #000 30%, transparent 78%);
  pointer-events: none;
}

/* 紫 / 青两团光晕，缓慢漂移 */
.glow {
  position: absolute;
  border-radius: var(--radius-full);
  filter: blur(90px);
  pointer-events: none;
}

.glow-violet {
  width: 480px;
  height: 480px;
  top: -140px;
  left: -120px;
  background-color: var(--color-violet-600);
  opacity: 0.35;
  animation: drift-a 18s var(--ease-in-out) infinite alternate;
}

.glow-mint {
  width: 420px;
  height: 420px;
  right: -100px;
  bottom: -160px;
  background-color: var(--color-mint-600);
  opacity: 0.2;
  animation: drift-b 22s var(--ease-in-out) infinite alternate;
}

@keyframes drift-a {
  to {
    transform: translate(64px, 48px) scale(1.12);
  }
}

@keyframes drift-b {
  to {
    transform: translate(-56px, -36px) scale(1.08);
  }
}

.brand-head {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.brand-name {
  font-size: 30px;
  font-weight: 700;
  letter-spacing: -0.01em;
  /* 主色渐变字（与侧边栏 Logo 同款） */
  background: linear-gradient(
    120deg,
    var(--color-violet-300) 0%,
    var(--color-violet-500) 55%,
    var(--color-violet-700) 100%
  );
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.brand-sub {
  font-size: 11px;
  font-weight: 500;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--sidebar-fg-muted);
}

/* 产品能力列表 */
.brand-features {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: var(--space-7);
}

.feature {
  display: flex;
  align-items: flex-start;
  gap: var(--space-4);
}

.feature-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  flex-shrink: 0;
  border-radius: var(--radius-md);
  background-color: rgba(255 255 255 / 0.06);
  border: 1px solid rgba(255 255 255 / 0.08);
}

.feature-icon.is-violet {
  color: var(--color-violet-400);
}

.feature-icon.is-mint {
  color: var(--color-mint-400);
}

.feature-icon.is-cyan {
  color: var(--color-cyan-500);
}

.feature-title {
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-inverse);
}

.feature-desc {
  margin-top: 2px;
  font-size: var(--font-size-sm);
  color: var(--sidebar-fg-muted);
}

.brand-foot {
  position: relative;
  font-size: var(--font-size-xs);
  color: var(--sidebar-fg-muted);
}

/* ===================== 右：登录表单 ===================== */
.form-panel {
  position: relative;
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: var(--spacing-page);
  background-color: var(--color-background);
}

.login-box {
  width: 100%;
  max-width: 360px;
  animation: fade-up var(--duration-slower) var(--ease-out) both;
}

@keyframes fade-up {
  from {
    opacity: 0;
    transform: translateY(14px);
  }
}

.login-title {
  margin: 0;
  font-size: var(--font-size-3xl);
  font-weight: var(--font-weight-bold);
  letter-spacing: var(--tracking-tight);
  color: var(--color-text-1);
}

.login-subtitle {
  margin: var(--space-2) 0 var(--space-8);
  font-size: var(--font-size-base);
  color: var(--color-text-3);
}

.login-btn {
  width: 100%;
  margin-top: var(--space-2);
  background-image: var(--button-primary-gradient);
  border: none;
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.2em;
}

.login-btn:hover:not(.is-disabled) {
  background-image: var(--button-primary-gradient-hover);
}

.login-hint {
  margin-top: var(--space-6);
  text-align: center;
  font-size: var(--font-size-xs);
  color: var(--color-text-4);
}

.form-foot {
  position: absolute;
  bottom: var(--space-4);
  font-size: var(--font-size-xs);
  color: var(--color-text-4);
}

/* ===================== 响应式：窄屏收起品牌面板 ===================== */
@media (max-width: 960px) {
  .brand-panel {
    display: none;
  }
}
</style>
