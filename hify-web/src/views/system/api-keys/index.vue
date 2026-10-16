<template>
  <PageHeader>
    <template #actions>
      <el-button type="primary" @click="openCreate">生成 Key</el-button>
    </template>
  </PageHeader>

  <div class="card">
    <!-- 搜索 / 筛选栏 -->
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
      <template #keyHint="{ row }">
        <code class="key-hint">{{ row.keyHint }}</code>
      </template>
      <template #appName="{ row }">
        {{ appName(row.appId) }}
      </template>
      <template #status="{ row }">
        <el-switch
          :model-value="row.status === 'ENABLED'"
          @change="(v: boolean | string | number) => handleToggle(row, v)"
        />
      </template>
      <template #expiresAt="{ row }">
        {{ row.expiresAt || '永不过期' }}
      </template>
      <template #lastUsedAt="{ row }">
        {{ row.lastUsedAt || '—' }}
      </template>
      <template #actions="{ row }">
        <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
        <el-button link type="danger" @click="handleDelete(row)">删除</el-button>
      </template>
    </HifyTable>
  </div>

  <!-- 新建 / 编辑弹窗 -->
  <HifyFormDialog
    ref="dlgRef"
    v-model="dlgVisible"
    :title="editingId ? '编辑 Key' : '生成 Key'"
    :rules="formRules"
    :on-submit="onSubmit"
  >
    <template #default="{ model }">
      <el-form-item label="名称" prop="name">
        <el-input v-model="model.name" placeholder="如「IM机器人用」" maxlength="64" />
      </el-form-item>
      <el-form-item label="归属应用" prop="appId">
        <el-select v-model="model.appId" placeholder="不绑定（仅能调 /v1/open/ping）" clearable style="width: 100%">
          <el-option v-for="a in apps" :key="a.id" :value="a.id" :label="a.name" />
        </el-select>
        <div class="form-hint">对话接口按归属应用决定用哪个应用的模型 / 提示词 / 知识库，成本也记在该应用上；不绑定则调对话接口报 6005。</div>
      </el-form-item>
      <el-form-item label="过期时间" prop="expiresAt">
        <el-date-picker
          v-model="model.expiresAt"
          type="datetime"
          placeholder="留空 = 永不过期"
          value-format="YYYY-MM-DD HH:mm:ss"
          style="width: 100%"
          clearable
        />
      </el-form-item>
    </template>
  </HifyFormDialog>

  <!-- 一次性明文展示：仅此一次，关闭后不可再查 -->
  <el-dialog v-model="secretVisible" title="Key 已生成" width="560px" align-center :close-on-click-modal="false">
    <el-alert type="warning" :closable="false" show-icon title="完整 Key 只显示这一次，请立即复制保存，关闭后无法再次查看。" />
    <div class="secret-body">
      <el-input v-model="secretKey" readonly>
        <template #append>
          <el-button @click="copySecret">复制</el-button>
        </template>
      </el-input>
      <div class="secret-example">
        <div class="secret-example-title">验证连通性：</div>
        <code>curl -H "Authorization: Bearer {{ secretKey }}" {{ origin }}/v1/open/ping</code>
      </div>
      <div class="secret-example">
        <div class="secret-example-title">对话（OpenAI 兼容；stream 传 true 为流式，model 字段被忽略、以归属应用绑定的模型为准）：</div>
        <code>curl -N -X POST {{ origin }}/v1/open/chat/completions -H "Authorization: Bearer {{ secretKey }}" -H "Content-Type: application/json" -d '{"messages":[{"role":"user","content":"你好"}],"stream":true}'</code>
      </div>
    </div>
    <template #footer>
      <el-button type="primary" @click="secretVisible = false">我已保存</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import type { FormRules } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import HifyFormDialog from '@/components/HifyFormDialog.vue'
import { useConfirm } from '@/composables/useConfirm'
import { notifySuccess } from '@/utils/notify'
import {
  changeApiKeyStatus,
  createApiKey,
  deleteApiKey,
  getApiKeyPage,
  updateApiKey,
  type ApiKey,
  type ApiKeyPayload,
  type ApiKeyStatus,
} from '@/api/system/apiKey'
import { getAppPage, type App } from '@/api/system/app'
import type { PageQuery, PageResult } from '@/types'

const tableRef = ref<HifyTableExpose>()

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

const columns = [
  { label: '名称', prop: 'name', minWidth: 160 },
  { label: 'Key', prop: 'keyHint', slot: 'keyHint', minWidth: 200 },
  { label: '归属应用', prop: 'appName', slot: 'appName', minWidth: 140 },
  { label: '状态', prop: 'status', slot: 'status', width: 80 },
  { label: '过期时间', prop: 'expiresAt', slot: 'expiresAt', width: 170 },
  { label: '最近使用', prop: 'lastUsedAt', slot: 'lastUsedAt', width: 170 },
  { label: '创建时间', prop: 'createTime', width: 170 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 120 },
]

// 归属应用下拉 + id→名称（照 views/app/index.vue 的 kbName 模式，兜底显示 id）
const apps = ref<App[]>([])

function appName(id?: string): string {
  if (!id) return '未绑定'
  return apps.value.find((a) => a.id === id)?.name ?? `已删除(${id})`
}

onMounted(async () => {
  // 拉失败不阻塞页面（名字回落到显示 id）；pageSize=100 是分页插件上限
  try {
    apps.value = (await getAppPage({ page: 1, pageSize: 100 })).list ?? []
  } catch {
    apps.value = []
  }
})

// 搜索 / 筛选
const keyword = ref('')
const statusFilter = ref<ApiKeyStatus | ''>('')

function fetchPage(params: PageQuery): Promise<PageResult<ApiKey>> {
  return getApiKeyPage({
    ...params,
    keyword: keyword.value || undefined,
    status: statusFilter.value || undefined,
  })
}

function handleSearch() {
  tableRef.value?.search()
}

// 新建 / 编辑弹窗
const dlgRef = ref<HifyFormDialogExpose>()

interface HifyFormDialogExpose {
  open: (data?: Record<string, any>) => void
}
const dlgVisible = ref(false)
const editingId = ref<string | null>(null)

const formRules = computed<FormRules>(() => ({
  name: [
    { required: true, message: '请输入名称', trigger: 'blur' },
    { max: 64, message: '名称最长 64 字符', trigger: 'blur' },
  ],
}))

function openCreate() {
  editingId.value = null
  dlgRef.value?.open()
}

function openEdit(row: ApiKey) {
  editingId.value = row.id
  dlgRef.value?.open({ name: row.name, appId: row.appId ?? '', expiresAt: row.expiresAt ?? '' })
}

function toPayload(model: Record<string, any>): ApiKeyPayload {
  return {
    name: model.name,
    appId: model.appId || undefined,
    expiresAt: model.expiresAt || undefined,
  }
}

async function onSubmit(model: Record<string, any>): Promise<void> {
  if (editingId.value) {
    await updateApiKey(editingId.value, toPayload(model))
    notifySuccess('保存成功')
    tableRef.value?.refresh()
    return
  }
  // 创建成功：弹出一次性明文展示
  const created = await createApiKey(toPayload(model))
  tableRef.value?.refresh()
  showSecret(created.apiKey)
}

// 启用 / 停用
async function handleToggle(row: ApiKey, value: boolean | string | number) {
  const target: ApiKeyStatus = value ? 'ENABLED' : 'DISABLED'
  await changeApiKeyStatus(row.id, target)
  notifySuccess(target === 'ENABLED' ? '已启用' : '已停用，立即失效')
  tableRef.value?.refresh()
}

// 删除
async function handleDelete(row: ApiKey) {
  const ok = await useConfirm(() => deleteApiKey(row.id), {
    message: `确认删除 Key「${row.name}」？删除后立即失效，不可恢复`,
  })()
  if (ok) tableRef.value?.refresh()
}

// 一次性明文
const secretVisible = ref(false)
const secretKey = ref('')
const origin = window.location.origin

function showSecret(plaintext: string) {
  secretKey.value = plaintext
  secretVisible.value = true
}

async function copySecret() {
  await navigator.clipboard.writeText(secretKey.value)
  notifySuccess('已复制')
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

.key-hint {
  font-family: var(--font-mono, monospace);
  font-size: 13px;
}

.form-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
  margin-top: 4px;
}

.secret-body {
  margin-top: var(--space-3);
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.secret-example {
  background: var(--el-fill-color-light);
  border-radius: 4px;
  padding: var(--space-2) var(--space-3);
  font-size: 12px;
}

.secret-example-title {
  color: var(--el-text-color-secondary);
  margin-bottom: 4px;
}

.secret-example code {
  font-family: var(--font-mono, monospace);
  word-break: break-all;
}
</style>
