<template>
  <!-- 空白布局（登录页） -->
  <router-view v-if="isBlank" />

  <!-- 主布局：深色侧边栏 + 浅色内容区 -->
  <el-container v-else class="layout">
    <el-aside
      :width="collapsed ? `${sidebarWidthCollapsed}px` : `${sidebarWidth}px`"
      class="aside"
      :class="{ 'is-collapsed': collapsed }"
    >
      <!-- 顶部 Logo -->
      <div class="logo">
        <span v-if="collapsed" class="logo-name">H</span>
        <template v-else>
          <span class="logo-name">Hify</span>
          <span class="logo-sub">AI Agent Platform</span>
        </template>
      </div>

      <!-- 菜单 -->
      <el-menu
        router
        :default-active="activeMenu"
        :collapse="collapsed"
        :collapse-transition="false"
        class="menu"
      >
        <template v-for="item in menuItems" :key="item.path">
          <el-sub-menu v-if="item.children" :index="item.path">
            <template #title>
              <el-icon><component :is="item.icon" /></el-icon>
              <span>{{ item.title }}</span>
            </template>
            <el-menu-item v-for="child in item.children" :key="child.path" :index="child.path">
              <el-icon><component :is="child.icon" /></el-icon>
              <span>{{ child.title }}</span>
            </el-menu-item>
          </el-sub-menu>

          <el-menu-item v-else :index="item.path">
            <el-icon><component :is="item.icon" /></el-icon>
            <span>{{ item.title }}</span>
          </el-menu-item>
        </template>
      </el-menu>

      <!-- 底部：折叠按钮 + 版本号 -->
      <div class="sidebar-footer">
        <button class="collapse-btn" type="button" @click="collapsed = !collapsed">
          <el-icon><component :is="collapsed ? 'Expand' : 'Fold'" /></el-icon>
          <span v-show="!collapsed" class="collapse-label">收起侧栏</span>
        </button>
        <div v-show="!collapsed" class="version">v0.1.0</div>
      </div>
    </el-aside>

    <div class="main-container">
      <!-- 顶栏：面包屑 + 用户信息 -->
      <header class="topbar">
        <el-breadcrumb separator="/" class="breadcrumb">
          <el-breadcrumb-item v-for="(crumb, i) in breadcrumbs" :key="i">
            {{ crumb }}
          </el-breadcrumb-item>
        </el-breadcrumb>
        <el-dropdown trigger="click" @command="handleUserCommand">
          <div class="user-area">
            <el-avatar :size="28" class="user-avatar">{{ avatarText }}</el-avatar>
            <span class="user-name">{{ displayName }}</span>
            <el-icon class="user-caret"><ArrowDown /></el-icon>
          </div>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="change-password">修改密码</el-dropdown-item>
              <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </header>

      <el-main class="main">
        <router-view />
      </el-main>

      <!-- 修改密码弹窗 -->
      <ChangePasswordDialog v-model="changePasswordVisible" />
    </div>
  </el-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { logout } from '@/api/auth'
import ChangePasswordDialog from '@/components/ChangePasswordDialog.vue'

interface MenuChild {
  path: string
  title: string
  icon: string
}

interface MenuItem {
  path: string
  title: string
  icon: string
  children?: MenuChild[]
}

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const isBlank = computed(() => Boolean(route.meta.blank))

// 顶栏用户信息 + 下拉（修改密码 / 退出登录）
const displayName = computed(() => userStore.username || '未登录')
const avatarText = computed(() => (displayName.value ? displayName.value.charAt(0) : '未'))
const changePasswordVisible = ref(false)

async function handleUserCommand(command: string | number | object) {
  if (command === 'change-password') {
    changePasswordVisible.value = true
  } else if (command === 'logout') {
    await handleLogout()
  }
}

async function handleLogout() {
  try {
    await logout()
  } catch {
    // 忽略：即使后端退出失败，也清除本地态并跳转
  }
  userStore.logout()
  router.push('/login')
}

const collapsed = ref(false)
const sidebarWidth = 220
const sidebarWidthCollapsed = 64

// 侧边菜单（与 router 的 meta.title / meta.icon 对应）
const menuItems: MenuItem[] = [
  { path: '/app', title: '应用管理', icon: 'User' },
  { path: '/chat', title: '对话', icon: 'ChatDotRound' },
  { path: '/knowledge', title: '知识库', icon: 'Document' },
  { path: '/workflow', title: '工作流', icon: 'Share' },
  { path: '/llm/providers', title: '模型接入', icon: 'Setting' },
  { path: '/mcp', title: 'MCP 服务', icon: 'Connection' },
  { path: '/cost', title: '成本用量', icon: 'Money' },
  { path: '/audit', title: '审计日志', icon: 'Tickets' },
  {
    path: '/system',
    title: '系统管理',
    icon: 'Tools',
    children: [
      { path: '/system/users', title: '用户管理', icon: 'UserFilled' },
      { path: '/system/api-keys', title: 'API Key', icon: 'Key' },
    ],
  },
]

// 侧边栏高亮：二级页面（meta.parentPath）高亮其一级菜单
const activeMenu = computed(() => route.meta.parentPath ?? route.path)

// 面包屑：按当前路径在菜单树中查找（含父级分组）
const breadcrumbs = computed(() => {
  for (const item of menuItems) {
    if (item.path === route.path) return [item.title]
    if (item.children) {
      const child = item.children.find((c) => c.path === route.path)
      if (child) return [item.title, child.title]
    }
  }
  // 二级页面（如 /knowledge/:id）：以一级菜单标题作父级
  if (route.meta.parentPath) {
    const parent = menuItems.find((m) => m.path === route.meta.parentPath)
    if (parent) return [parent.title, String(route.meta.title ?? '')]
  }
  return [String(route.meta.title ?? '')]
})
</script>

<style scoped>
.layout {
  height: 100%;
}

/* 深色侧边栏（近黑，与浅色内容区形成对比） */
.aside {
  display: flex;
  flex-direction: column;
  background-color: var(--sidebar-bg);
  border-right: 1px solid var(--sidebar-border);
  transition: width var(--duration-normal) var(--ease-out);
  overflow: hidden;
}

/* ---- 顶部 Logo ---- */
.logo {
  height: 84px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  border-bottom: 1px solid var(--sidebar-border);
}

.logo-name {
  font-size: 22px;
  font-weight: 700;
  letter-spacing: 0.01em;
  /* 主色渐变字 */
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

.logo-sub {
  font-size: 10px;
  font-weight: 500;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--sidebar-fg-muted);
}

/* ---- 菜单 ---- */
.menu {
  flex: 1;
  overflow-y: auto;
  border-right: none;
  padding: var(--space-2);
  /* 覆盖 Element Plus 菜单变量，让菜单吃深色主题 */
  --el-menu-bg-color: transparent;
  --el-menu-text-color: var(--sidebar-fg);
  --el-menu-hover-bg-color: var(--sidebar-item-hover-bg);
  --el-menu-hover-text-color: var(--sidebar-item-active-fg);
  --el-menu-active-color: var(--sidebar-item-active-fg);
}

.menu :deep(.el-menu-item),
.menu :deep(.el-sub-menu__title) {
  position: relative;
  height: 40px;
  line-height: 40px;
  margin: 2px 0;
  border-radius: var(--sidebar-item-radius);
  color: var(--sidebar-fg); /* 默认白色文字 */
  background-color: transparent; /* 默认透明背景 */
  transition: var(--transition-colors);
}

/* hover 微亮（rgba 白 10%） */
.menu :deep(.el-menu-item:hover),
.menu :deep(.el-sub-menu__title:hover) {
  background-color: var(--sidebar-item-hover-bg);
  color: var(--sidebar-item-active-fg);
}

/* 选中态：微亮背景 + 左侧 3px 主色竖线 */
.menu :deep(.el-menu-item.is-active) {
  background-color: var(--sidebar-item-active-bg);
  color: var(--sidebar-item-active-fg);
  font-weight: var(--font-weight-medium);
}

.aside:not(.is-collapsed) .menu :deep(.el-menu > .el-menu-item.is-active)::before {
  content: '';
  position: absolute;
  left: calc(-1 * var(--space-2));
  top: 50%;
  transform: translateY(-50%);
  width: 3px;
  height: 20px;
  border-radius: var(--radius-full);
  background-color: var(--sidebar-accent);
}

/* 折叠态：菜单去掉内边距，图标居中 */
.aside.is-collapsed .menu {
  padding: var(--space-1);
}

/* ---- 底部 ---- */
.sidebar-footer {
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-2);
  border-top: 1px solid var(--sidebar-border);
}

.collapse-btn {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  height: 36px;
  padding: 0 var(--space-3);
  border: none;
  border-radius: var(--sidebar-item-radius);
  background-color: transparent;
  color: var(--sidebar-fg);
  font-family: var(--font-sans);
  font-size: var(--font-size-base);
  cursor: pointer;
  transition: var(--transition-colors);
}

.collapse-btn:hover {
  background-color: var(--sidebar-item-hover-bg);
  color: var(--sidebar-item-active-fg);
}

.aside.is-collapsed .collapse-btn {
  justify-content: center;
  padding: 0;
}

.version {
  text-align: center;
  font-size: 11px;
  letter-spacing: 0.06em;
  color: var(--sidebar-fg-muted);
}

/* ---- 右侧：顶栏 + 内容区 ---- */
.main-container {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.topbar {
  height: var(--topbar-height);
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 var(--spacing-page);
  background-color: var(--color-surface);
  border-bottom: 1px solid var(--color-border);
}

.breadcrumb :deep(.el-breadcrumb__inner) {
  color: var(--color-text-3);
  font-weight: var(--font-weight-normal);
}

.breadcrumb :deep(.el-breadcrumb__item:last-child .el-breadcrumb__inner) {
  color: var(--color-text-1);
  font-weight: var(--font-weight-medium);
}

.user-area {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  cursor: pointer;
}

.user-caret {
  font-size: 12px;
  color: var(--color-text-3);
}

.user-avatar {
  background: var(--button-primary-gradient);
  color: #fff;
  font-size: 13px;
}

.user-name {
  font-size: var(--font-size-base);
  color: var(--color-text-1);
}

/* 内容区：浅灰底，白色卡片浮于其上 */
.main {
  background-color: var(--color-bg-secondary);
  padding: var(--spacing-page);
  overflow: auto;
}
</style>
