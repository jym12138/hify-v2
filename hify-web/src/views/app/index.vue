<template>
  <PageHeader>
    <template #actions>
      <el-button type="primary" @click="openCreate">新建应用</el-button>
    </template>
  </PageHeader>

  <div class="card">
    <!-- 搜索 / 筛选栏 -->
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索名称 / 编码"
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
      <template #appCode="{ row }">
        <code class="app-code">{{ row.appCode }}</code>
      </template>
      <template #appType="{ row }">
        <el-tag size="small" :type="row.appType === 'WORKFLOW' ? 'warning' : 'info'">
          {{ APP_TYPE_LABEL[row.appType as AppType] ?? row.appType }}
        </el-tag>
      </template>
      <template #model="{ row }">
        <template v-if="row.appType === 'WORKFLOW'">
          <span class="text-secondary">—</span>
        </template>
        <template v-else-if="row.modelName">
          <el-tag size="small" type="info">{{ row.modelName }}</el-tag>
        </template>
        <span v-else class="text-secondary">未配置</span>
      </template>
      <template #kb="{ row }">
        <template v-if="row.appType === 'WORKFLOW'">
          <span class="text-secondary">—</span>
        </template>
        <template v-else-if="row.kbIds?.length">
          <el-tag v-for="id in row.kbIds" :key="id" size="small" type="info" class="kb-tag">
            {{ kbName(id) }}
          </el-tag>
        </template>
        <span v-else class="text-secondary">未绑定</span>
      </template>
      <template #workflow="{ row }">
        <template v-if="row.appType !== 'WORKFLOW'">
          <span class="text-secondary">—</span>
        </template>
        <template v-else-if="workflowName(row.wfDefinitionId)">
          <el-tag size="small" type="success">{{ workflowName(row.wfDefinitionId) }}</el-tag>
        </template>
        <span v-else class="text-danger">未绑定</span>
      </template>
      <template #status="{ row }">
        <el-switch
          :model-value="row.status === 'ENABLED'"
          @change="(v: boolean | string | number) => handleToggle(row, v)"
        />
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
    :title="editingId ? '编辑应用' : '新建应用'"
    :rules="formRules"
    :on-submit="onSubmit"
  >
    <template #default="{ model }">
      <el-form-item label="应用编码" prop="appCode">
        <el-input
          v-model="model.appCode"
          :disabled="!!editingId"
          placeholder="字母开头，字母/数字/中划线，创建后不可改"
          maxlength="64"
        />
      </el-form-item>
      <el-form-item label="应用名称" prop="name">
        <el-input v-model="model.name" placeholder="如「HR 问答助手」" maxlength="64" />
      </el-form-item>
      <el-form-item label="描述" prop="description">
        <el-input v-model="model.description" type="textarea" :rows="2" maxlength="512" show-word-limit />
      </el-form-item>
      <el-form-item label="应用类型" prop="appType">
        <el-radio-group v-model="model.appType" :disabled="!!editingId">
          <el-radio-button value="CHAT">对话型</el-radio-button>
          <el-radio-button value="WORKFLOW">工作流型</el-radio-button>
        </el-radio-group>
        <div class="form-tip">
          {{
            editingId
              ? '应用类型创建后不可改（改类型等于换一个应用）'
              : '对话型 = 绑模型 + 知识库，直接问答；工作流型 = 绑一个工作流，发消息触发一次运行'
          }}
        </div>
      </el-form-item>
      <template v-if="model.appType === 'WORKFLOW'">
        <el-form-item label="绑定工作流" prop="wfDefinitionId">
          <el-select
            v-model="model.wfDefinitionId"
            placeholder="选择工作流（可空，发消息时会提示未绑定）"
            clearable
            filterable
            style="width: 100%"
          >
            <el-option
              v-for="wf in workflowOptions"
              :key="wf.id"
              :value="wf.id"
              :label="wf.name"
            >
              <span>{{ wf.name }}</span>
              <el-tag size="small" :type="DEFINITION_STATUS_TAG[wf.status]" class="option-tag">
                {{ DEFINITION_STATUS_LABEL[wf.status] }}
              </el-tag>
            </el-option>
          </el-select>
          <div class="form-tip">
            只有<strong>已发布</strong>的工作流能用于对话；草稿可在工作流画布上点「运行」调试
          </div>
        </el-form-item>
      </template>
      <template v-else>
      <el-form-item label="对话模型" prop="modelId">
        <el-select
          v-model="model.modelId"
          placeholder="选择启用的对话模型（可空）"
          clearable
          filterable
          style="width: 100%"
        >
          <el-option v-for="m in modelOptions" :key="m.id" :value="m.id" :label="m.name">
            <span>{{ m.name }}</span>
            <span class="option-model-name">{{ m.modelName }}</span>
          </el-option>
        </el-select>
        <div v-if="!modelOptions.length" class="form-tip">暂无启用的对话模型，请先到「模型接入」配置</div>
      </el-form-item>
      <el-form-item label="知识库" prop="kbIds">
        <el-select
          v-model="model.kbIds"
          multiple
          clearable
          filterable
          placeholder="选择知识库（可空，空 = 不启用 RAG）"
          style="width: 100%"
        >
          <el-option v-for="kb in kbOptions" :key="kb.id" :value="kb.id" :label="kb.name" />
        </el-select>
        <div class="form-tip">
          绑定的知识库会在对话时先检索，命中内容作为资料拼进提示词并返回引用；未绑定则走普通对话
        </div>
      </el-form-item>
      <el-form-item label="提示词模板" prop="promptTemplate">
        <el-input
          v-model="model.promptTemplate"
          type="textarea"
          :rows="6"
          maxlength="8000"
          show-word-limit
          placeholder="系统提示词，对话时拼装在消息前；可空"
        />
      </el-form-item>
      </template>
    </template>
  </HifyFormDialog>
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
  APP_TYPE_LABEL,
  changeAppStatus,
  createApp,
  deleteApp,
  getAppDetail,
  getAppPage,
  getChatModelOptions,
  updateApp,
  type App,
  type AppType,
  type ChatModelOption,
} from '@/api/system/app'
import { getKnowledgeBasePage, type KnowledgeBase } from '@/api/knowledge'
import {
  DEFINITION_STATUS_LABEL,
  DEFINITION_STATUS_TAG,
  getWorkflowDefinitionPage,
  type WorkflowDefinition,
} from '@/api/workflow'
import type { PageQuery, PageResult } from '@/types'

const tableRef = ref<HifyTableExpose>()

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

const columns = [
  { label: '应用名称', prop: 'name', minWidth: 160 },
  { label: '编码', prop: 'appCode', slot: 'appCode', minWidth: 140 },
  { label: '类型', prop: 'appType', slot: 'appType', width: 100 },
  { label: '对话模型', prop: 'modelId', slot: 'model', minWidth: 160 },
  { label: '知识库', prop: 'kbIds', slot: 'kb', minWidth: 160 },
  { label: '绑定工作流', prop: 'wfDefinitionId', slot: 'workflow', minWidth: 160 },
  { label: '状态', prop: 'status', slot: 'status', width: 80 },
  { label: '创建时间', prop: 'createTime', width: 170 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 120 },
]

// 搜索 / 筛选
const keyword = ref('')
const statusFilter = ref<App['status'] | ''>('')

function fetchPage(params: PageQuery): Promise<PageResult<App>> {
  return getAppPage({
    ...params,
    keyword: keyword.value || undefined,
    status: statusFilter.value || undefined,
  })
}

function handleSearch() {
  tableRef.value?.search()
}

// 对话模型下拉（llm 模块：启用中的 CHAT 模型）
const modelOptions = ref<ChatModelOption[]>([])

// 知识库下拉（knowledge 模块：启用中的知识库）+ id → 名称映射（列表列展示用）
const kbOptions = ref<KnowledgeBase[]>([])
const kbNameMap = computed(() => new Map(kbOptions.value.map((kb) => [kb.id, kb.name])))

function kbName(id: string): string {
  return kbNameMap.value.get(id) ?? `已删除(${id})`
}

// 工作流下拉（workflow 模块：所有定义，含草稿——草稿也要能绑，只是不能用于对话）+ id → 名称映射
const workflowOptions = ref<WorkflowDefinition[]>([])
const workflowNameMap = computed(() => new Map(workflowOptions.value.map((wf) => [wf.id, wf.name])))

function workflowName(id?: string): string {
  if (!id) return ''
  return workflowNameMap.value.get(id) ?? `已删除(${id})`
}

onMounted(async () => {
  try {
    const result = await getChatModelOptions()
    modelOptions.value = result.list
  } catch {
    // 下拉加载失败不阻塞页面，表单中展示空态提示
  }
  try {
    const result = await getKnowledgeBasePage({ page: 1, pageSize: 100, status: 'ENABLED' })
    kbOptions.value = result.list
  } catch {
    // 同上：知识库列表拉取失败不影响应用管理主流程
  }
  try {
    const result = await getWorkflowDefinitionPage({ page: 1, pageSize: 100 })
    workflowOptions.value = result.list
  } catch {
    // 同上：工作流列表拉取失败不影响应用管理主流程
  }
})

// 新建 / 编辑弹窗
const dlgRef = ref<HifyFormDialogExpose>()

interface HifyFormDialogExpose {
  open: (data?: Record<string, any>) => void
}
const dlgVisible = ref(false)
const editingId = ref<string | null>(null)

const formRules = computed<FormRules>(() => ({
  appCode: [
    { required: true, message: '请输入应用编码', trigger: 'blur' },
    {
      pattern: /^[a-zA-Z][a-zA-Z0-9-]{1,63}$/,
      message: '字母开头，仅含字母/数字/中划线，2-64 位',
      trigger: 'blur',
    },
  ],
  name: [
    { required: true, message: '请输入应用名称', trigger: 'blur' },
    { max: 64, message: '应用名称最长 64 字符', trigger: 'blur' },
  ],
}))

function openCreate() {
  editingId.value = null
  dlgRef.value?.open({ appType: 'CHAT' })
}

async function openEdit(row: App) {
  editingId.value = row.id
  // 详情回显 promptTemplate 与 kbIds（后端更新为全量语义，字段必须完整带回，否则会被清空）
  const detail = await getAppDetail(row.id)
  dlgRef.value?.open({
    appCode: detail.appCode,
    name: detail.name,
    description: detail.description ?? '',
    appType: detail.appType,
    modelId: detail.modelId || '',
    kbIds: detail.kbIds ?? [],
    promptTemplate: detail.promptTemplate ?? '',
    wfDefinitionId: detail.wfDefinitionId || '',
  })
}

async function onSubmit(model: Record<string, any>): Promise<void> {
  // 工作流型应用不涉及模型/知识库/提示词：更新是全量语义，不显式清空会把上一次的配置留着，
  // 让「这个应用到底走哪条链路」变得看不出来
  const isWorkflow = model.appType === 'WORKFLOW'
  const kbIds: string[] = isWorkflow ? [] : (model.kbIds ?? [])
  if (editingId.value) {
    await updateApp(editingId.value, {
      name: model.name,
      description: model.description || undefined,
      modelId: isWorkflow ? undefined : model.modelId || undefined,
      promptTemplate: isWorkflow ? undefined : model.promptTemplate || undefined,
      kbIds,
      wfDefinitionId: isWorkflow ? model.wfDefinitionId || undefined : undefined,
    })
    notifySuccess('保存成功')
    tableRef.value?.refresh()
    return
  }
  await createApp({
    appCode: model.appCode,
    name: model.name,
    description: model.description || undefined,
    appType: model.appType as AppType,
    modelId: isWorkflow ? undefined : model.modelId || undefined,
    promptTemplate: isWorkflow ? undefined : model.promptTemplate || undefined,
    kbIds,
    wfDefinitionId: isWorkflow ? model.wfDefinitionId || undefined : undefined,
  })
  notifySuccess('创建成功')
  tableRef.value?.refresh()
}

// 启用 / 停用
async function handleToggle(row: App, value: boolean | string | number) {
  const target: App['status'] = value ? 'ENABLED' : 'DISABLED'
  await changeAppStatus(row.id, target)
  notifySuccess(target === 'ENABLED' ? '已启用' : '已停用')
  tableRef.value?.refresh()
}

// 删除
async function handleDelete(row: App) {
  const ok = await useConfirm(() => deleteApp(row.id), {
    message: `确认删除应用「${row.name}」？删除后可通过相同编码重建`,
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

.app-code {
  font-family: var(--font-mono, monospace);
  font-size: 13px;
}

.text-secondary {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.option-model-name {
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

.kb-tag {
  margin: 1px 4px 1px 0;
}

.text-danger {
  color: var(--el-color-danger);
  font-size: 13px;
}

.option-tag {
  float: right;
  margin-top: 4px;
}
</style>
