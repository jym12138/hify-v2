<template>
  <div class="sidebar-nav" :class="{ 'is-collapsed': collapsed }">
    <!-- Logo：实底 violet 方块 + 名称 -->
    <div class="logo">
      <span class="logo-mark">H</span>
      <div v-show="!collapsed" class="logo-text">
        <span class="logo-name">Hify</span>
        <span class="logo-sub">Agent Platform</span>
      </div>
    </div>

    <!-- 菜单：按「工作 / 构建 / 治理」分组 -->
    <nav class="menu" aria-label="主导航">
      <template v-for="group in menuGroups" :key="group.title">
        <div v-if="!collapsed" class="menu-group-label">{{ group.title }}</div>
        <div v-else class="menu-group-rule" aria-hidden="true" />

        <template v-for="item in group.items" :key="item.path">
          <!-- 带二级菜单的分组 -->
          <div v-if="item.children" class="menu-group">
            <!-- 折叠态点父级直接去第一个子页面，避免出现打不开的「死」图标 -->
            <router-link
              v-if="collapsed"
              :to="item.children[0].path"
              class="menu-item"
              :class="{ 'is-active': isItemActive(item) }"
              :title="item.title"
              @click="emit('navigate')"
            >
              <component :is="item.icon" class="menu-icon" />
            </router-link>
            <button
              v-else
              type="button"
              class="menu-item"
              :class="{ 'is-active': isItemActive(item) }"
              :aria-expanded="openGroups[item.path]"
              @click="handleGroupClick(item.path)"
            >
              <component :is="item.icon" class="menu-icon" />
              <span class="menu-label">{{ item.title }}</span>
              <ChevronDown class="menu-caret" :class="{ 'is-open': openGroups[item.path] }" />
            </button>

            <div v-show="!collapsed && openGroups[item.path]" class="submenu">
              <router-link
                v-for="child in item.children"
                :key="child.path"
                :to="child.path"
                class="menu-item menu-subitem"
                :class="{ 'is-active': activeMenu === child.path }"
                @click="emit('navigate')"
              >
                <component :is="child.icon" class="menu-icon" />
                <span class="menu-label">{{ child.title }}</span>
              </router-link>
            </div>
          </div>

          <!-- 普通菜单 -->
          <router-link
            v-else
            :to="item.path"
            class="menu-item"
            :class="{ 'is-active': activeMenu === item.path }"
            :title="collapsed ? item.title : undefined"
            @click="emit('navigate')"
          >
            <component :is="item.icon" class="menu-icon" />
            <span v-if="!collapsed" class="menu-label">{{ item.title }}</span>
          </router-link>
        </template>
      </template>
    </nav>

    <!-- 底部：折叠按钮 + 版本号 -->
    <div class="sidebar-footer">
      <button
        v-if="!isMobile"
        class="collapse-btn"
        type="button"
        :title="collapsed ? '展开侧栏' : '收起侧栏'"
        @click="toggleCollapsed"
      >
        <PanelLeftOpen v-if="collapsed" class="menu-icon" />
        <PanelLeftClose v-else class="menu-icon" />
        <span v-show="!collapsed" class="collapse-label">收起侧栏</span>
      </button>
      <div v-show="!collapsed" class="version">v0.1.0</div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch, type Component } from 'vue'
import { useRoute } from 'vue-router'
import {
  ChevronDown,
  CircleDollarSign,
  KeyRound,
  LayoutGrid,
  Library,
  MessageCircle,
  PanelLeftClose,
  PanelLeftOpen,
  Plug,
  ScrollText,
  Settings,
  Users,
  Workflow,
  Wrench,
} from '@lucide/vue'

interface MenuChild {
  path: string
  title: string
  icon: Component
}

interface MenuItem {
  path: string
  title: string
  icon: Component
  children?: MenuChild[]
}

interface MenuGroup {
  title: string
  items: MenuItem[]
}

const props = defineProps<{
  /** 是否折叠为纯图标模式（v-model:collapsed，与 App.vue 共用） */
  collapsed: boolean
  /** 窄屏抽屉中打开（不显示折叠按钮） */
  isMobile?: boolean
}>()

const emit = defineEmits<{ navigate: [] }>()

const route = useRoute()

// 与 App.vue 共用的折叠状态（桌面端持久化）
const collapsedModel = defineModel<boolean>('collapsed', { required: true })

function toggleCollapsed() {
  collapsedModel.value = !collapsedModel.value
}

// 侧边菜单：先按使用阶段分组，再列页面（与 router 的 meta.title / meta.icon 对应）
const menuGroups: MenuGroup[] = [
  {
    title: '工作',
    items: [
      { path: '/app', title: '应用管理', icon: LayoutGrid },
      { path: '/chat', title: '对话', icon: MessageCircle },
    ],
  },
  {
    title: '构建',
    items: [
      { path: '/knowledge', title: '知识库', icon: Library },
      { path: '/workflow', title: '工作流', icon: Workflow },
      { path: '/llm/providers', title: '模型接入', icon: Plug },
      { path: '/mcp', title: 'MCP 服务', icon: Wrench },
    ],
  },
  {
    title: '治理',
    items: [
      { path: '/cost', title: '成本用量', icon: CircleDollarSign },
      { path: '/audit', title: '审计日志', icon: ScrollText },
      {
        path: '/system',
        title: '系统管理',
        icon: Settings,
        children: [
          { path: '/system/users', title: '用户管理', icon: Users },
          { path: '/system/api-keys', title: 'API Key', icon: KeyRound },
        ],
      },
    ],
  },
]

const menuItems: MenuItem[] = menuGroups.flatMap((group) => group.items)

// 侧边栏高亮：二级页面（meta.parentPath）高亮其一级菜单
const activeMenu = computed(() => String(route.meta.parentPath ?? route.path))

// 分组展开状态：命中子路由时自动展开
const openGroups = ref<Record<string, boolean>>({
  '/system': route.path.startsWith('/system'),
})

watch(
  () => route.path,
  (path) => {
    for (const item of menuItems) {
      if (item.children?.some((child) => child.path === path)) {
        openGroups.value[item.path] = true
      }
    }
  },
)

// 分组高亮：子路由命中时，折叠态下也要能看出当前在哪个分组
function isItemActive(item: MenuItem): boolean {
  if (item.children) {
    return activeMenu.value === item.path || item.children.some((c) => c.path === activeMenu.value)
  }
  return activeMenu.value === item.path
}

function handleGroupClick(path: string) {
  openGroups.value[path] = !openGroups.value[path]
}
</script>

<style scoped>
.sidebar-nav {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background-color: var(--sidebar-bg);
  border-right: 1px solid var(--sidebar-border);
}

/* ---- Logo ---- */
.logo {
  height: 60px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 var(--space-4);
  border-bottom: 1px solid var(--sidebar-border);
}

.logo-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  flex: none;
  border-radius: var(--radius-md);
  background-color: var(--color-violet-500);
  box-shadow: 0 0 0 1px rgba(255, 255, 255 / 0.12), 0 4px 12px -2px rgb(87 79 240 / 0.5);
  color: #fff;
  font-size: 14px;
  font-weight: 700;
  letter-spacing: -0.02em;
}

.logo-text {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.logo-name {
  font-size: 15px;
  font-weight: 600;
  letter-spacing: -0.01em;
  color: var(--sidebar-logo-fg);
  line-height: 1.1;
}

.logo-sub {
  font-size: 9px;
  font-weight: 500;
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: var(--sidebar-fg-muted);
  white-space: nowrap;
}

/* ---- 菜单 ---- */
.menu {
  flex: 1;
  overflow-x: hidden;
  overflow-y: auto;
  padding: var(--space-3) var(--space-2-5);
}

.menu::-webkit-scrollbar {
  width: 4px;
}

.menu-group-label {
  padding: 0 var(--space-2-5);
  margin: var(--space-4) 0 var(--space-1);
  font-size: 11px;
  font-weight: 500;
  letter-spacing: 0.02em;
  color: var(--sidebar-fg-muted);
}

.menu-group-label:nth-of-type(1) {
  margin-top: 0;
}

.menu-group-rule {
  height: 1px;
  margin: var(--space-3) var(--space-2-5);
  background-color: var(--sidebar-border);
}

.menu-group-rule:first-child {
  display: none;
}

.menu-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  height: 34px;
  padding: 0 var(--space-2-5);
  margin: 1px 0;
  border: none;
  border-radius: var(--radius-md);
  background-color: transparent;
  color: var(--sidebar-fg);
  font-family: var(--font-sans);
  font-size: 13px;
  text-align: left;
  text-decoration: none;
  white-space: nowrap;
  cursor: pointer;
  transition: var(--transition-colors);
}

.menu-item:hover {
  background-color: var(--sidebar-item-hover-bg);
  color: var(--sidebar-item-active-fg);
}

/* 选中态：柔和的 violet 底 + 白字 + 图标变亮 */
.menu-item.is-active {
  background-color: var(--sidebar-item-active-bg);
  color: var(--sidebar-item-active-fg);
  font-weight: 500;
  box-shadow: inset 0 0 0 1px rgba(255, 255 255 / 0.06);
}

.menu-item.is-active .menu-icon {
  color: var(--color-violet-300);
}

.menu-icon {
  flex-shrink: 0;
  width: 17px;
  height: 17px;
  color: var(--sidebar-fg-muted);
  transition: var(--transition-colors);
}

.menu-item:hover .menu-icon {
  color: var(--sidebar-item-active-fg);
}

.menu-label {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
}

.menu-caret {
  flex-shrink: 0;
  width: 14px;
  height: 14px;
  color: var(--sidebar-fg-muted);
  transition: transform 150ms var(--ease-out);
}

.menu-caret.is-open {
  transform: rotate(180deg);
}

.submenu {
  position: relative;
  margin: 2px 0 2px var(--space-4);
  padding-left: var(--space-3);
  border-left: 1px solid var(--sidebar-border);
}

.menu-subitem {
  height: 30px;
  font-size: 12.5px;
}

.menu-subitem .menu-icon {
  width: 15px;
  height: 15px;
}

/* 折叠态：图标居中 */
.sidebar-nav.is-collapsed .logo {
  justify-content: center;
  padding: 0;
}

.sidebar-nav.is-collapsed .menu {
  padding: var(--space-3) var(--space-2);
}

.sidebar-nav.is-collapsed .menu-item {
  justify-content: center;
  padding: 0;
  height: 36px;
}

/* ---- 底部 ---- */
.sidebar-footer {
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-2);
  border-top: 1px solid var(--sidebar-border);
}

.collapse-btn {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  height: 34px;
  padding: 0 var(--space-2-5);
  border: none;
  border-radius: var(--radius-md);
  background-color: transparent;
  color: var(--sidebar-fg-muted);
  font-family: var(--font-sans);
  font-size: 13px;
  cursor: pointer;
  transition: var(--transition-colors);
}

.collapse-btn:hover {
  background-color: var(--sidebar-item-hover-bg);
  color: var(--sidebar-item-active-fg);
}

.sidebar-nav.is-collapsed .collapse-btn {
  justify-content: center;
  padding: 0;
}

.version {
  padding: 0 var(--space-2-5);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  color: var(--sidebar-fg-muted);
}
</style>
