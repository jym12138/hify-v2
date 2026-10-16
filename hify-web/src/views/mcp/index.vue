<template>
  <PageHeader>
    <template #actions>
      <el-button type="primary" @click="openCreate">接入 MCP 服务器</el-button>
    </template>
  </PageHeader>

  <div class="card">
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索名称"
        clearable
        class="toolbar-keyword"
        @keyup.enter="handleSearch"
        @clear="handleSearch"
      />
      <el-select v-model="statusFilter" placeholder="全部状态" clearable class="toolbar-status">
        <el-option value="ENABLED" label="启用" />
        <el-option value="DISABLED" label="停用" />
      </el-select>
      <el-button @click="handleSearch">搜索</el-button>
    </div>

    <HifyTable ref="tableRef" :columns="columns" :api="fetchPage">
      <template #name="{ row }">
        <div class="cell-name">{{ row.name }}</div>
        <div v-if="row.description" class="cell-desc">{{ row.description }}</div>
      </template>
      <template #endpointUrl="{ row }">
        <TextOverflow :text="row.endpointUrl" />
        <div class="cell-desc">{{ transportLabel(row.transport) }}</div>
      </template>
      <template #authType="{ row }">
        <span v-if="row.authType === 'NONE'" class="cell-muted">无认证</span>
        <span v-else>{{ row.authHeaderName || '认证头' }}</span>
      </template>
      <template #status="{ row }">
        <el-tag :type="row.status === 'ENABLED' ? 'success' : 'info'" size="small">
          {{ row.status === 'ENABLED' ? '启用' : '停用' }}
        </el-tag>
      </template>
      <template #toolCount="{ row }">
        <el-button link type="primary" @click="openTools(row)">
          {{ row.toolCount }} 个<span v-if="Number(row.enabledToolCount) < Number(row.toolCount)" class="cell-muted">
            （启用 {{ row.enabledToolCount }}）</span>
        </el-button>
      </template>
      <template #lastSync="{ row }">
        <template v-if="row.lastSyncTime">
          <el-tag :type="row.lastSyncStatus === 'SUCCESS' ? 'success' : 'danger'" size="small">
            {{ row.lastSyncStatus === 'SUCCESS' ? '成功' : '失败' }}
          </el-tag>
          <div class="cell-desc">{{ row.lastSyncTime }}</div>
          <el-tooltip v-if="row.lastSyncError" :content="row.lastSyncError" placement="top">
            <div class="cell-desc cell-error">{{ row.lastSyncError }}</div>
          </el-tooltip>
        </template>
        <span v-else class="cell-muted">尚未同步</span>
      </template>
      <template #actions="{ row }">
        <el-button link type="primary" :loading="testingId === row.id" @click="handleTest(row)">测试</el-button>
        <el-button link type="primary" :loading="syncingId === row.id" @click="handleSync(row)">同步</el-button>
        <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
        <el-button link type="danger" @click="handleDelete(row)">删除</el-button>
      </template>
    </HifyTable>
  </div>

  <!-- 新建 / 编辑 -->
  <HifyFormDialog
    ref="dlgRef"
    v-model="dlgVisible"
    :title="editingId ? '编辑 MCP 服务器' : '接入 MCP 服务器'"
    width="560px"
    :rules="formRules"
    :on-submit="onSubmit"
  >
    <template #default="{ model }">
      <el-form-item label="名称" prop="name">
        <el-input v-model="model.name" placeholder="如「内部工单系统」" maxlength="64" />
      </el-form-item>
      <el-form-item label="用途说明" prop="description">
        <el-input v-model="model.description" placeholder="选填，说明这个服务器提供什么工具" maxlength="512" />
      </el-form-item>
      <el-form-item label="端点地址" prop="endpointUrl">
        <el-input v-model="model.endpointUrl" placeholder="http://10.0.0.8:8000/mcp" maxlength="512" />
        <div class="form-hint">MCP 服务器的 HTTP 端点。只支持远程 HTTP，不支持 stdio 类本地服务器。</div>
      </el-form-item>
      <el-form-item label="传输方式" prop="transport">
        <el-select v-model="model.transport" style="width: 100%">
          <el-option value="STREAMABLE_HTTP" label="Streamable HTTP（2025-03-26 起，推荐）" />
          <!-- 老版握手（GET 建流 → 读 endpoint 事件 → 响应从流上回来）尚未实现，选它会被后端拒绝，
               所以直接禁用，避免选得出来却用不了 -->
          <el-option value="HTTP_SSE" label="HTTP + SSE（老版 2024-11-05，暂不支持）" disabled />
        </el-select>
        <div class="form-hint">当前只支持 Streamable HTTP（POST 到端点）。老版 HTTP+SSE 传输尚未实现。</div>
      </el-form-item>
      <el-form-item label="认证方式" prop="authType">
        <el-select v-model="model.authType" style="width: 100%">
          <el-option value="NONE" label="无认证" />
          <el-option value="HEADER" label="固定请求头" />
        </el-select>
      </el-form-item>
      <template v-if="model.authType === 'HEADER'">
        <el-form-item label="认证头名称" prop="authHeaderName">
          <el-input v-model="model.authHeaderName" placeholder="Authorization 或 X-Api-Key" maxlength="128" />
        </el-form-item>
        <el-form-item label="认证头取值" prop="authHeaderValue">
          <el-input
            v-model="model.authHeaderValue"
            type="password"
            show-password
            :placeholder="editingId && hasStoredAuth ? '留空 = 不修改已保存的值' : '如 Bearer sk-xxxx'"
            maxlength="1024"
          />
          <div class="form-hint">
            取值经 AES-256-GCM 加密落库，保存后任何接口都不再回显（包括编辑页）。
          </div>
        </el-form-item>
      </template>
      <el-form-item label="状态" prop="status">
        <el-switch v-model="model.status" active-value="ENABLED" inactive-value="DISABLED" />
        <span class="form-hint-inline">停用后其下所有工具都无法被工作流调用。</span>
      </el-form-item>
    </template>
  </HifyFormDialog>

  <!-- 工具清单抽屉 -->
  <McpToolDrawer ref="drawerRef" @changed="() => tableRef?.refresh()" />
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type { FormRules } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import HifyFormDialog from '@/components/HifyFormDialog.vue'
import TextOverflow from '@/components/TextOverflow.vue'
import McpToolDrawer from './components/McpToolDrawer.vue'
import { useConfirm } from '@/composables/useConfirm'
import { notifySuccess, notifyWarning } from '@/utils/notify'
import {
  createMcpServer,
  deleteMcpServer,
  getMcpServerPage,
  syncMcpTools,
  testMcpServer,
  updateMcpServer,
  MCP_TRANSPORT_LABEL,
  type McpServer,
  type McpServerPayload,
  type McpServerQuery,
  type McpStatus,
  type McpTransport,
} from '@/api/mcp'
import type { PageQuery, PageResult } from '@/types'

const tableRef = ref<HifyTableExpose>()
const drawerRef = ref<McpToolDrawerExpose>()

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

interface McpToolDrawerExpose {
  open: (server: McpServer) => void
}

const columns = [
  { label: '名称', prop: 'name', slot: 'name', minWidth: 180 },
  { label: '端点', prop: 'endpointUrl', slot: 'endpointUrl', minWidth: 220 },
  { label: '认证', prop: 'authType', slot: 'authType', width: 140 },
  { label: '状态', prop: 'status', slot: 'status', width: 80 },
  { label: '工具', prop: 'toolCount', slot: 'toolCount', width: 130 },
  { label: '上次同步', prop: 'lastSync', slot: 'lastSync', width: 180 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 220 },
]

// 搜索 / 筛选
const keyword = ref('')
const statusFilter = ref<McpStatus | ''>('')

function fetchPage(params: PageQuery): Promise<PageResult<McpServer>> {
  const query: McpServerQuery = {
    ...params,
    keyword: keyword.value || undefined,
    status: statusFilter.value || undefined,
  }
  return getMcpServerPage(query)
}

function handleSearch() {
  tableRef.value?.search()
}

// 新建 / 编辑
const dlgRef = ref<HifyFormDialogExpose>()
const dlgVisible = ref(false)
const editingId = ref<string | null>(null)
const hasStoredAuth = ref(false)

interface HifyFormDialogExpose {
  open: (data?: Record<string, any>) => void
}

const formRules = computed<FormRules>(() => ({
  name: [
    { required: true, message: '请输入名称', trigger: 'blur' },
    { max: 64, message: '名称最长 64 字符', trigger: 'blur' },
  ],
  endpointUrl: [
    { required: true, message: '请输入端点地址', trigger: 'blur' },
    {
      // 与后端 McpHttpClient.parseUri 的校验保持一致：只允许 http/https，且不带 user:pass@
      pattern: /^https?:\/\/[^\s/]+/i,
      message: '须以 http:// 或 https:// 开头',
      trigger: 'blur',
    },
  ],
  authHeaderName: [{ required: true, message: '请输入认证头名称', trigger: 'blur' }],
  authHeaderValue: [
    {
      // 不能简单写 required：编辑态下留空是合法输入（= 沿用已存的认证值，因为后端从不回传它）
      validator: (_rule, value: string, callback: (error?: Error) => void) => {
        if (value) return callback()
        if (editingId.value && hasStoredAuth.value) return callback()
        callback(new Error(editingId.value ? '该服务器尚未配置认证值，请输入' : '请输入认证头取值'))
      },
      trigger: 'blur',
    },
  ],
}))

function openCreate() {
  editingId.value = null
  hasStoredAuth.value = false
  dlgRef.value?.open({
    name: '',
    description: '',
    endpointUrl: '',
    transport: 'STREAMABLE_HTTP',
    protocolVersion: '',
    authType: 'NONE',
    authHeaderName: '',
    authHeaderValue: '',
    status: 'ENABLED',
  })
}

function openEdit(row: McpServer) {
  editingId.value = row.id
  hasStoredAuth.value = row.hasAuth
  // authHeaderValue 刻意不回填：后端从不回传该值，留空即「不修改」
  dlgRef.value?.open({
    name: row.name,
    description: row.description ?? '',
    endpointUrl: row.endpointUrl,
    transport: row.transport,
    protocolVersion: row.protocolVersion,
    authType: row.authType,
    authHeaderName: row.authHeaderName ?? '',
    authHeaderValue: '',
    status: row.status,
  })
}

function toPayload(model: Record<string, any>): McpServerPayload {
  return {
    name: model.name,
    description: model.description || undefined,
    endpointUrl: model.endpointUrl,
    transport: model.transport,
    protocolVersion: model.protocolVersion || undefined,
    authType: model.authType,
    authHeaderName: model.authType === 'HEADER' ? model.authHeaderName || undefined : undefined,
    authHeaderValue: model.authType === 'HEADER' ? model.authHeaderValue || undefined : undefined,
    status: model.status,
  }
}

async function onSubmit(model: Record<string, any>): Promise<void> {
  if (editingId.value) {
    await updateMcpServer(editingId.value, toPayload(model))
    notifySuccess('保存成功')
    tableRef.value?.refresh()
    return
  }
  const created = await createMcpServer(toPayload(model))
  tableRef.value?.refresh()
  notifySuccess(`已接入「${created.name}」，建议接着点「测试」验证连通性`)
}

// 测试连接
const testingId = ref<string | null>(null)

async function handleTest(row: McpServer) {
  testingId.value = row.id
  try {
    const result = await testMcpServer(row.id)
    if (result.success) {
      notifySuccess(
        `连通成功（${result.latencyMs}ms）：${result.serverName ?? '未知服务器'} ${result.serverVersion ?? ''}，` +
          `协议 ${result.protocolVersion}，发现 ${result.toolCount} 个工具`,
        { duration: 6000 },
      )
    } else {
      notifyWarning(`连接失败：${result.errorMessage ?? '未知原因'}`, { duration: 8000 })
    }
  } finally {
    testingId.value = null
  }
}

// 同步工具
const syncingId = ref<string | null>(null)

async function handleSync(row: McpServer) {
  syncingId.value = row.id
  try {
    const result = await syncMcpTools(row.id)
    if (result.success) {
      notifySuccess(
        `同步完成：新增 ${result.added}、刷新 ${result.updated}、移除 ${result.removed}，共 ${result.total} 个工具`,
        { duration: 6000 },
      )
      tableRef.value?.refresh()
    } else {
      // 失败原因同时写进了 last_sync_error，刷新后表格上也能看到
      notifyWarning(`同步失败：${result.errorMessage ?? '未知原因'}`, { duration: 8000 })
      tableRef.value?.refresh()
    }
  } finally {
    syncingId.value = null
  }
}

/** 表格插槽里的 row 是 any，直接拿它索引 Record<McpTransport, string> 过不了类型检查 */
function transportLabel(transport: McpTransport): string {
  return MCP_TRANSPORT_LABEL[transport] ?? transport
}

function openTools(row: McpServer) {
  drawerRef.value?.open(row)
}

async function handleDelete(row: McpServer) {
  const ok = await useConfirm(() => deleteMcpServer(row.id), {
    message: `确认删除 MCP 服务器「${row.name}」？其工具清单缓存会一并删除，引用了这些工具的工作流节点将运行失败`,
  })()
  if (ok) tableRef.value?.refresh()
}
</script>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--spacing-gap);
}

.toolbar-keyword {
  width: 240px;
}

.toolbar-status {
  width: 160px;
}

.cell-name {
  font-weight: 500;
}

.cell-desc {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
  margin-top: 2px;
}

.cell-muted {
  color: var(--el-text-color-secondary);
}

.cell-error {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  color: var(--el-color-danger);
}

.form-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
  margin-top: 4px;
}

.form-hint-inline {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  margin-left: var(--space-3);
}
</style>
