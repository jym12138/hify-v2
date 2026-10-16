# hify-web

hify 前端工程：Vue 3 + TypeScript + Vite + Element Plus（工作流画布后续接入 LogicFlow）。

## 环境要求

- Node.js 18+（本机已验证 Node 24）
- npm 10+

## 常用命令

```bash
# 安装依赖
npm install

# 启动开发服务器（默认 http://localhost:5173，/api 代理到后端 8080）
npm run dev

# 类型检查
npm run type-check

# 生产构建
npm run build

# 预览构建产物
npm run preview
```

## 目录结构

```
hify-web/
├── public/            # 静态资源
├── src/
│   ├── App.vue        # 主布局（左侧菜单栏 + 右侧 router-view）
│   ├── api/           # 接口（health.ts 等，配合 utils/request.ts）
│   ├── assets/        # 静态资源
│   ├── components/    # 公共组件
│   ├── router/        # 路由（按功能模块划分）
│   ├── stores/        # 状态（Pinia）
│   ├── styles/        # 全局样式
│   ├── types/         # 共享类型
│   ├── utils/         # 工具（request.ts、sse.ts）
│   └── views/         # 页面（login/app/chat/knowledge/workflow/llm/cost/audit/system）
├── .env.development   # 开发环境变量
├── .env.production    # 生产环境变量
└── vite.config.ts     # Vite 配置（/api 代理）
```

## 约定

- 后端统一返回 `Result<T>`（`{ code, message, data }`，`code === 200` 成功），`src/utils/request.ts` 已做解包与错误提示。
- 鉴权使用 sa-token：请求头 `satoken`，token 暂存于 `localStorage.hify_token`。
- 流式接口（对话、工作流进度）用 `fetch + ReadableStream`，见 `src/utils/sse.ts`。
