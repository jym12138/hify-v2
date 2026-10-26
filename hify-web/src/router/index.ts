import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    icon?: string
    /** 页面标题区域的描述文字 */
    description?: string
    /** 空白布局（无侧边菜单），登录页等使用 */
    blank?: boolean
    /** 二级页面所属的一级菜单路径：用于面包屑父级与侧边栏高亮（如 /knowledge/:id → /knowledge） */
    parentPath?: string
  }
}

/**
 * 功能路由：按 CLAUDE.md 模块划分（system / llm / knowledge / workflow / chat / mcp / cost / audit）。
 * 除 /login 为空白布局外，其余均在 App.vue 布局的 router-view 中渲染。
 */
const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/login/index.vue'),
    meta: { title: '登录', blank: true },
  },
  { path: '/', redirect: '/app' },

  // 应用管理（对话型）
  {
    path: '/app',
    name: 'AppList',
    component: () => import('@/views/app/index.vue'),
    meta: {
      title: '应用管理',
      icon: 'Grid',
      description: '创建与管理对话型、工作流型应用，配置模型、知识库与提示词。',
    },
  },

  // 对话
  {
    path: '/chat',
    name: 'Chat',
    component: () => import('@/views/chat/index.vue'),
    meta: { title: '对话', icon: 'ChatDotRound', description: '与知识库进行 RAG 对话，查看回答的引用溯源。' },
  },

  // 知识库 RAG
  {
    path: '/knowledge',
    name: 'Knowledge',
    component: () => import('@/views/knowledge/index.vue'),
    meta: { title: '知识库', icon: 'Document', description: '上传文档、分段与向量化，管理检索范围。' },
  },
  {
    path: '/knowledge/:id',
    name: 'KnowledgeDetail',
    component: () => import('@/views/knowledge/detail.vue'),
    meta: {
      title: '知识库文档',
      icon: 'Document',
      description: '上传与解析文档，查看分段与向量化结果。',
      parentPath: '/knowledge',
    },
  },

  // 工作流编排
  {
    path: '/workflow',
    name: 'Workflow',
    component: () => import('@/views/workflow/index.vue'),
    meta: { title: '工作流', icon: 'Share', description: '用可视化画布编排 LLM、知识检索、条件分支等节点。' },
  },
  {
    path: '/workflow/:id',
    name: 'WorkflowCanvas',
    component: () => import('@/views/workflow/detail.vue'),
    meta: {
      title: '工作流编排',
      icon: 'Share',
      description: '用可视化画布编排 LLM、知识检索、条件分支等节点。',
      parentPath: '/workflow',
    },
  },
  {
    path: '/workflow/:id/history',
    name: 'WorkflowHistory',
    component: () => import('@/views/workflow/history.vue'),
    meta: {
      title: '运行历史',
      icon: 'Share',
      description: '工作流的历次运行记录与节点执行明细。',
      parentPath: '/workflow',
    },
  },

  // 模型接入（OpenAI 兼容 Provider）
  {
    path: '/llm/providers',
    name: 'LlmProviders',
    component: () => import('@/views/llm/index.vue'),
    meta: { title: '模型接入', icon: 'Connection', description: '配置 OpenAI 兼容的模型供应商与 API Key。' },
  },

  // MCP 服务接入（作为 MCP 客户端消费外部服务器暴露的工具）
  {
    path: '/mcp',
    name: 'Mcp',
    component: () => import('@/views/mcp/index.vue'),
    meta: {
      title: 'MCP 服务',
      icon: 'Connection',
      description: '接入外部 MCP 服务器，同步其工具清单，供工作流的 MCP 工具节点调用。',
    },
  },

  // 成本/用量
  {
    path: '/cost',
    name: 'Cost',
    component: () => import('@/views/cost/index.vue'),
    meta: { title: '成本用量', icon: 'Money', description: '查看 token 用量与调用成本统计。' },
  },

  // 审计日志
  {
    path: '/audit',
    name: 'Audit',
    component: () => import('@/views/audit/index.vue'),
    meta: { title: '审计日志', icon: 'Tickets', description: '操作审计与登录日志，追踪敏感行为。' },
  },

  // 系统管理
  {
    path: '/system/users',
    name: 'SystemUsers',
    component: () => import('@/views/system/users/index.vue'),
    meta: { title: '用户管理', icon: 'User', description: '管理系统用户与角色权限。' },
  },
  {
    path: '/system/api-keys',
    name: 'SystemApiKeys',
    component: () => import('@/views/system/api-keys/index.vue'),
    meta: { title: 'API Key', icon: 'Key', description: '生成与管理对外调用的 API Key。' },
  },
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
})

// 登录守卫：无 token 时跳登录页
router.beforeEach((to) => {
  const token = localStorage.getItem('hify_token')
  if (to.path !== '/login' && !token) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router
