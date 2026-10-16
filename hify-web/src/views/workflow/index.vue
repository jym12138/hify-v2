<template>
  <PageHeader>
    <template #actions>
      <el-button type="primary" @click="openCreate">新建工作流</el-button>
    </template>
  </PageHeader>

  <div class="card">
    <!-- 搜索 / 筛选栏 -->
    <div class="toolbar">
      <el-select
        v-model="appFilter"
        placeholder="全部应用"
        clearable
        filterable
        class="toolbar-app"
        @change="handleSearch"
      >
        <el-option v-for="app in apps" :key="app.id" :value="app.id" :label="app.name" />
      </el-select>
      <el-input
        v-model="keyword"
        placeholder="搜索工作流名称"
        clearable
        class="toolbar-keyword"
        @keyup.enter="handleSearch"
        @clear="handleSearch"
      />
      <el-select v-model="statusFilter" placeholder="全部状态" clearable class="toolbar-status">
        <el-option
          v-for="(label, value) in DEFINITION_STATUS_LABEL"
          :key="value"
          :value="value"
          :label="label"
        />
      </el-select>
      <el-button @click="handleSearch">搜索</el-button>
    </div>

    <HifyTable ref="tableRef" :columns="columns" :api="fetchPage">
      <template #appName="{ row }">
        <el-tag v-if="appName(row.appId)" size="small" type="info">{{ appName(row.appId) }}</el-tag>
        <span v-else class="text-secondary">应用已删除</span>
      </template>
      <template #version="{ row }">
        <span class="text-secondary">v{{ row.version }}</span>
      </template>
      <template #status="{ row }">
        <el-tag size="small" :type="DEFINITION_STATUS_TAG[row.status as WorkflowDefinitionStatus]">
          {{ DEFINITION_STATUS_LABEL[row.status as WorkflowDefinitionStatus] || row.status }}
        </el-tag>
      </template>
      <template #actions="{ row }">
        <el-button link type="primary" @click="goCanvas(row)">编排</el-button>
        <el-button link type="primary" @click="goHistory(row)">运行历史</el-button>
        <el-button
          v-if="row.status === 'DRAFT'"
          link
          type="success"
          @click="handlePublish(row, 'PUBLISHED')"
        >
          发布
        </el-button>
        <el-button v-else link type="warning" @click="handlePublish(row, 'DRAFT')">
          转为草稿
        </el-button>
        <el-button link type="danger" @click="handleDelete(row)">删除</el-button>
      </template>
    </HifyTable>
  </div>

  <!-- 新建弹窗：只填归属应用与名称，画布在详情页编排 -->
  <HifyFormDialog
    ref="dlgRef"
    v-model="dlgVisible"
    title="新建工作流"
    :rules="formRules"
    label-width="90px"
    width="520px"
    :on-submit="onSubmit"
  >
    <template #default="{ model }">
      <el-form-item label="归属应用" prop="appId">
        <el-select
          v-model="model.appId"
          placeholder="选择工作流所属的应用"
          filterable
          style="width: 100%"
        >
          <el-option v-for="app in apps" :key="app.id" :value="app.id" :label="app.name">
            <span>{{ app.name }}</span>
            <span class="option-code">{{ app.appCode }}</span>
          </el-option>
        </el-select>
        <div class="form-tip">工作流挂在应用下，供该应用编排流程时使用。</div>
      </el-form-item>
      <el-form-item label="名称" prop="name">
        <el-input v-model="model.name" placeholder="如「文档问答流程」" maxlength="128" />
      </el-form-item>
    </template>
  </HifyFormDialog>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import type { FormRules } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import HifyFormDialog from '@/components/HifyFormDialog.vue'
import { useConfirm } from '@/composables/useConfirm'
import { notifySuccess } from '@/utils/notify'
import { getAppPage, type App } from '@/api/system/app'
import {
  DEFINITION_STATUS_LABEL,
  DEFINITION_STATUS_TAG,
  createWorkflowDefinition,
  deleteWorkflowDefinition,
  getWorkflowDefinitionPage,
  updateWorkflowDefinition,
  type WorkflowDefinition,
  type WorkflowDefinitionQuery,
  type WorkflowDefinitionStatus,
} from '@/api/workflow'
import type { PageQuery, PageResult } from '@/types'

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

interface HifyFormDialogExpose {
  open: (data?: Record<string, any>) => void
}

const router = useRouter()
const tableRef = ref<HifyTableExpose>()

const columns = [
  { label: '名称', prop: 'name', minWidth: 200 },
  { label: '归属应用', prop: 'appId', slot: 'appName', minWidth: 150 },
  { label: '版本', prop: 'version', slot: 'version', width: 80 },
  { label: '状态', prop: 'status', slot: 'status', width: 90 },
  { label: '更新时间', prop: 'updateTime', width: 170 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 260 },
]

// ---------------- 搜索 / 筛选 ----------------

const keyword = ref('')
const statusFilter = ref<WorkflowDefinitionStatus | ''>('')
const appFilter = ref('')

function fetchPage(params: PageQuery): Promise<PageResult<WorkflowDefinition>> {
  const query: WorkflowDefinitionQuery = {
    ...params,
    appId: appFilter.value || undefined,
    keyword: keyword.value || undefined,
    status: statusFilter.value || undefined,
  }
  return getWorkflowDefinitionPage(query)
}

function handleSearch() {
  tableRef.value?.search()
}

// ---------------- 应用下拉（同时用于列表里的归属应用展示） ----------------

const apps = ref<App[]>([])

function appName(appId: string): string {
  return apps.value.find((a) => a.id === appId)?.name ?? ''
}

onMounted(async () => {
  try {
    // 内部平台应用数量有限，一次拉满即可（后端 pageSize 上限 100）
    const result = await getAppPage({ page: 1, pageSize: 100 })
    apps.value = result.list ?? []
  } catch {
    // 应用列表仅用于下拉与名称展示，加载失败不阻塞工作流列表
  }
})

// ---------------- 新建 ----------------

const dlgRef = ref<HifyFormDialogExpose>()
const dlgVisible = ref(false)

const formRules = computed<FormRules>(() => ({
  appId: [{ required: true, message: '请选择归属应用', trigger: 'change' }],
  name: [
    { required: true, message: '请输入工作流名称', trigger: 'blur' },
    { max: 128, message: '名称最长 128 字符', trigger: 'blur' },
  ],
}))

function openCreate() {
  dlgRef.value?.open({
    // 列表已按应用筛选时，默认沿用该应用；只有一个应用时直接选中
    appId: appFilter.value || (apps.value.length === 1 ? apps.value[0].id : ''),
    name: '',
  })
}

async function onSubmit(model: Record<string, any>): Promise<void> {
  const created = await createWorkflowDefinition({ appId: model.appId, name: model.name })
  notifySuccess('创建成功，去画布上编排节点')
  // 新建后画布是空的，直接进编排页，省一次点击
  router.push(`/workflow/${created.id}`)
}

// ---------------- 行操作 ----------------

function goCanvas(row: WorkflowDefinition) {
  router.push(`/workflow/${row.id}`)
}

function goHistory(row: WorkflowDefinition) {
  router.push(`/workflow/${row.id}/history`)
}

async function handlePublish(row: WorkflowDefinition, status: WorkflowDefinitionStatus) {
  const publishing = status === 'PUBLISHED'
  const ok = await useConfirm(
    () => updateWorkflowDefinition(row.id, { name: row.name, status }),
    {
      message: publishing
        ? `确认发布工作流「${row.name}」？`
        : `确认把「${row.name}」转为草稿？转草稿后不可被运行。`,
      confirmButtonText: publishing ? '发布' : '转为草稿',
      successText: publishing ? '已发布' : '已转为草稿',
    },
  )()
  if (ok) tableRef.value?.refresh()
}

async function handleDelete(row: WorkflowDefinition) {
  const ok = await useConfirm(() => deleteWorkflowDefinition(row.id), {
    message: `确认删除工作流「${row.name}」？其运行历史会一并删除。`,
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

.toolbar-app {
  width: 180px;
}

.toolbar-keyword {
  width: 220px;
}

.toolbar-status {
  width: 140px;
}

.text-secondary {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.option-code {
  float: right;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.form-tip {
  width: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.5;
}
</style>
