<template>
  <TooltipProvider :delay-duration="200">
    <!-- 空白布局（登录页） -->
    <router-view v-if="isBlank" />

    <!-- 主布局：深色侧栏（Tailwind Plus 应用外壳）+ 纸白内容区 -->
    <div v-else class="layout">
      <!-- 窄屏：侧栏改为抽屉 -->
      <Sheet v-model:open="mobileNavOpen">
        <SheetContent side="left" class="w-64 border-0 bg-[var(--sidebar-bg)] p-0 text-white">
          <SheetHeader class="sr-only">
            <SheetTitle>主导航</SheetTitle>
            <SheetDescription>选择要进入的功能</SheetDescription>
          </SheetHeader>
          <SidebarNav v-model:collapsed="mobileCollapsed" is-mobile @navigate="mobileNavOpen = false" />
        </SheetContent>
      </Sheet>

      <!-- 桌面侧栏 -->
      <aside class="aside" :class="{ 'is-collapsed': collapsed }">
        <SidebarNav v-model:collapsed="collapsed" />
      </aside>

      <div class="main-container">
        <!-- 顶栏：标题 + 描述 + 页面操作 / 用户菜单 -->
        <header class="topbar">
          <div class="topbar-leading">
            <button
              type="button"
              class="icon-btn lg:hidden"
              aria-label="打开导航"
              @click="mobileNavOpen = true"
            >
              <Menu class="size-5" />
            </button>

            <router-link
              v-if="backTarget && !pageHeader.hideBack.value"
              :to="backTarget"
              class="icon-btn"
              :title="`返回${parentTitle}`"
              :aria-label="`返回${parentTitle}`"
            >
              <ChevronLeft class="size-4" />
            </router-link>

            <div class="heading">
              <div class="heading-line">
                <h1 class="heading-title">{{ pageHeader.title.value }}</h1>
                <span v-if="parentTitle" class="heading-crumb">/ {{ parentTitle }}</span>
              </div>
              <p v-if="pageHeader.description.value" class="heading-desc">
                {{ pageHeader.description.value }}
              </p>
            </div>
          </div>

          <div class="topbar-trailing">
            <div v-if="pageHeader.actions.value" class="heading-actions">
              <component :is="pageHeader.actions.value" />
            </div>

            <span class="divider" aria-hidden="true" />

            <DropdownMenu>
              <DropdownMenuTrigger as-child>
                <button type="button" class="user-area">
                  <span class="user-avatar">{{ avatarText }}</span>
                  <span class="user-name">{{ displayName }}</span>
                  <ChevronDown class="user-caret" />
                </button>
              </DropdownMenuTrigger>
              <DropdownMenuContent align="end" class="w-40">
                <DropdownMenuItem @select="handleUserCommand('change-password')">
                  <KeyRound class="size-4" />
                  修改密码
                </DropdownMenuItem>
                <DropdownMenuSeparator />
                <DropdownMenuItem variant="destructive" @select="handleUserCommand('logout')">
                  <LogOut class="size-4" />
                  退出登录
                </DropdownMenuItem>
              </DropdownMenuContent>
            </DropdownMenu>
          </div>
        </header>

        <main class="main">
          <router-view />
        </main>

        <!-- 修改密码弹窗 -->
        <ChangePasswordDialog v-model="changePasswordVisible" />
      </div>
    </div>

    <!-- sonner 全局提示容器（登录页也需要） -->
    <Toaster position="top-center" :offset="16" />
    <GlobalConfirm />
  </TooltipProvider>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ChevronDown, ChevronLeft, KeyRound, LogOut, Menu } from '@lucide/vue'
import { useUserStore } from '@/stores/user'
import { logout } from '@/api/auth'
import ChangePasswordDialog from '@/components/ChangePasswordDialog.vue'
import GlobalConfirm from '@/components/GlobalConfirm.vue'
import SidebarNav from '@/components/layout/SidebarNav.vue'
import { usePageHeaderProvider } from '@/composables/usePageHeader'
import { Toaster } from '@/components/ui/sonner'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import { TooltipProvider } from '@/components/ui/tooltip'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const isBlank = computed(() => Boolean(route.meta.blank))

// 页头：由当前页面的 <PageHeader> 登记标题 / 描述 / 操作按钮
const pageHeader = usePageHeaderProvider()

// 二级页面（meta.parentPath）在页头显示返回链接 + 父级名称
const parentTitle = computed(() => {
  const parentPath = route.meta.parentPath
  if (!parentPath) return ''
  const parentRoute = router.getRoutes().find((r) => r.path === parentPath)
  return String(parentRoute?.meta?.title ?? '')
})
const backTarget = computed(() => (parentTitle.value ? String(route.meta.parentPath) : ''))

// 顶栏用户信息 + 下拉（修改密码 / 退出登录）
const displayName = computed(() => userStore.username || '未登录')
const avatarText = computed(() => (displayName.value ? displayName.value.charAt(0) : '未'))

const changePasswordVisible = ref(false)
const mobileNavOpen = ref(false)
// 抽屉内永远展开（用独立状态，避免折叠态被带入手机端）
const mobileCollapsed = ref(false)

function handleUserCommand(command: string) {
  if (command === 'change-password') {
    changePasswordVisible.value = true
  } else if (command === 'logout') {
    handleLogout()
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

// 侧栏折叠：桌面端持久化到 localStorage
const collapsed = ref(localStorage.getItem('hify_sidebar_collapsed') === '1')
watch(collapsed, (value) => {
  localStorage.setItem('hify_sidebar_collapsed', value ? '1' : '0')
})
</script>

<style scoped>
.layout {
  display: flex;
  height: 100%;
  background-color: var(--color-background);
}

/* ---------- 侧栏：墨黑容器，菜单本体在 SidebarNav ---------- */
.aside {
  flex-shrink: 0;
  width: var(--sidebar-width);
  background-color: var(--sidebar-bg);
  transition: width var(--duration-normal) var(--ease-out);
  overflow: hidden;
}

.aside.is-collapsed {
  width: var(--sidebar-width-collapsed);
}

/* ---------- 右侧容器 ---------- */
.main-container {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

/* 顶栏：页面标题 + 操作按钮，白底 1px 分隔 */
.topbar {
  min-height: var(--topbar-height);
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding: 0 var(--spacing-page);
  background-color: var(--color-surface);
  border-bottom: 1px solid var(--color-border);
}

.topbar-leading {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  min-width: 0;
}

.heading {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.heading-line {
  display: flex;
  align-items: center;
  gap: var(--space-1-5);
  min-width: 0;
}

.heading-title {
  margin: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: -0.01em;
  color: var(--color-text-1);
}

.heading-crumb {
  flex-shrink: 0;
  font-size: 12.5px;
  color: var(--color-text-3);
}

/* 描述与标题上下两行，超出截断——页头只占一条，把高度留给内容 */
.heading-desc {
  margin: 0;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 12px;
  line-height: 1.4;
  color: var(--color-text-3);
}

.topbar-trailing {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  flex-shrink: 0;
}

.heading-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.divider {
  width: 1px;
  height: 20px;
  background-color: var(--color-border);
}

.icon-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border: none;
  border-radius: var(--radius-md);
  background: transparent;
  color: var(--color-text-2);
  cursor: pointer;
  transition: var(--transition-colors);
}

.icon-btn:hover {
  background-color: var(--color-neutral-100);
  color: var(--color-text-1);
}

/* 用户区：轻容器（悬停给底色），比裸文字更耐看 */
.user-area {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 3px 8px 3px 3px;
  border: none;
  border-radius: var(--radius-full);
  background: transparent;
  font-family: var(--font-sans);
  cursor: pointer;
  outline: none;
  transition: var(--transition-colors);
}

.user-area:hover {
  background-color: var(--color-neutral-100);
}

.user-area:focus-visible {
  box-shadow: 0 0 0 2px var(--color-ring);
}

.user-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  border-radius: var(--radius-full);
  background-color: var(--color-violet-600);
  color: #fff;
  font-size: 12px;
  font-weight: 600;
}

.user-name {
  font-size: 13px;
  color: var(--color-text-1);
}

.user-caret {
  width: 13px;
  height: 13px;
  color: var(--color-text-3);
}

/* ---------- 响应式 ---------- */
@media (max-width: 1023px) {
  .aside {
    display: none;
  }
}

@media (max-width: 768px) {
  .topbar {
    padding: 0 var(--space-4);
  }

  .heading-desc {
    display: none;
  }

  .user-name,
  .user-caret {
    display: none;
  }

  .user-area {
    padding: 3px;
  }
}

/* 内容区：纸白底，面板浮于其上 */
.main {
  flex: 1;
  min-height: 0;
  padding: var(--spacing-page);
  overflow: auto;
}
</style>
