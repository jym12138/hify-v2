<template>
  <el-drawer
    v-model="visible"
    :title="documentName ? `分段预览 · ${documentName}` : '分段预览'"
    size="70%"
    destroy-on-close
  >
    <div v-if="documentId" class="drawer-body">
      <HifyTable :key="documentId" :columns="columns" :api="fetchPage">
        <template #chunkIndex="{ row }">
          <el-tag size="small" type="info">#{{ row.chunkIndex }}</el-tag>
        </template>
        <template #titlePath="{ row }">
          <span v-if="row.titlePath">{{ row.titlePath }}</span>
          <span v-else class="text-secondary">—</span>
        </template>
        <template #contentPreview="{ row }">
          <span class="segment-preview">{{ row.contentPreview }}</span>
        </template>
        <template #actions="{ row }">
          <el-button link type="primary" @click="openDetail(row)">查看全文</el-button>
        </template>
      </HifyTable>
    </div>
  </el-drawer>

  <!-- 全文弹窗（append-to-body：抽屉之上仍需可点，不能挂在抽屉内） -->
  <el-dialog
    v-model="detailVisible"
    :title="detail ? `分段 #${detail.chunkIndex} 全文` : '分段全文'"
    width="720px"
    append-to-body
    align-center
  >
    <div v-loading="detailLoading" class="segment-detail">
      <div v-if="detail" class="segment-detail-meta">
        <span>所属文档：{{ detail.documentName || '—' }}</span>
        <span v-if="detail.titlePath">标题路径：{{ detail.titlePath }}</span>
        <span v-if="detail.tokenCount != null">约 {{ detail.tokenCount }} tokens</span>
        <span v-if="detail.charOffset != null">字符偏移：{{ detail.charOffset }}</span>
      </div>
      <pre class="segment-detail-content">{{ detail?.content }}</pre>
    </div>
    <template #footer>
      <el-button @click="detailVisible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import HifyTable from '@/components/HifyTable.vue'
import { getSegmentDetail, getSegmentPage, type DocumentSegment, type DocumentSegmentDetail } from '@/api/knowledge'
import type { PageQuery, PageResult } from '@/types'

interface Props {
  documentId: string
  documentName?: string
}

const props = defineProps<Props>()
const visible = defineModel<boolean>({ default: false })

const columns = [
  { label: '段号', prop: 'chunkIndex', slot: 'chunkIndex', width: 80 },
  { label: '标题路径', prop: 'titlePath', slot: 'titlePath', minWidth: 180 },
  { label: '内容预览', prop: 'contentPreview', slot: 'contentPreview', minWidth: 320 },
  { label: 'tokens', prop: 'tokenCount', width: 90 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 100 },
]

function fetchPage(params: PageQuery): Promise<PageResult<DocumentSegment>> {
  return getSegmentPage({ ...params, documentId: props.documentId })
}

// 全文查看：列表只回 200 字预览，展开全文单独取详情
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<DocumentSegmentDetail | null>(null)

async function openDetail(row: DocumentSegment) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await getSegmentDetail(row.id)
  } catch {
    detailVisible.value = false
  } finally {
    detailLoading.value = false
  }
}
</script>

<style scoped>
.drawer-body {
  height: 100%;
}

.segment-preview {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  font-size: 13px;
  line-height: 1.6;
  color: var(--color-text-2, var(--el-text-color-regular));
}

.segment-detail {
  min-height: 120px;
}

.segment-detail-meta {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-4);
  margin-bottom: var(--space-3);
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.segment-detail-content {
  margin: 0;
  max-height: 56vh;
  overflow: auto;
  padding: var(--space-3);
  border-radius: var(--radius-md, 6px);
  background-color: var(--el-fill-color-light);
  font-family: var(--font-sans, inherit);
  font-size: 13px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
}

.text-secondary {
  color: var(--el-text-color-secondary);
}
</style>
