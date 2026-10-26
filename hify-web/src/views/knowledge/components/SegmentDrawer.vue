<template>
  <Sheet v-model:open="visible">
    <SheetContent
      side="right"
      class="flex flex-col gap-0 p-0 data-[side=right]:w-[70vw] data-[side=right]:sm:max-w-[70vw]"
    >
      <SheetHeader class="shrink-0 border-b px-6 py-4">
        <SheetTitle>{{ documentName ? `分段预览 · ${documentName}` : '分段预览' }}</SheetTitle>
        <SheetDescription class="sr-only">分段预览</SheetDescription>
      </SheetHeader>

      <div v-if="documentId" class="drawer-body">
        <HifyTable :key="documentId" :columns="columns" :api="fetchPage">
          <template #chunkIndex="{ row }">
            <Badge variant="secondary">#{{ row.chunkIndex }}</Badge>
          </template>
          <template #titlePath="{ row }">
            <span v-if="row.titlePath">{{ row.titlePath }}</span>
            <span v-else class="text-secondary">—</span>
          </template>
          <template #contentPreview="{ row }">
            <span class="segment-preview">{{ row.contentPreview }}</span>
          </template>
          <template #actions="{ row }">
            <Button variant="ghost" size="sm" class="h-7 px-2" @click="openDetail(row)">
              查看全文
            </Button>
          </template>
        </HifyTable>
      </div>
    </SheetContent>
  </Sheet>

  <!-- 全文弹窗（Dialog 自带 Portal，天然浮在抽屉之上） -->
  <Dialog v-model:open="detailVisible">
    <DialogContent
      class="flex max-h-[calc(100vh-4rem)] w-[720px] max-w-[calc(100vw-2rem)] flex-col overflow-hidden sm:max-w-[720px]"
    >
      <DialogHeader class="shrink-0">
        <DialogTitle>{{ detail ? `分段 #${detail.chunkIndex} 全文` : '分段全文' }}</DialogTitle>
        <DialogDescription class="sr-only">分段全文</DialogDescription>
      </DialogHeader>

      <div class="segment-detail">
        <div v-if="detailLoading" class="segment-loading">
          <Loader2 class="size-5 animate-spin" />
          <span>加载中…</span>
        </div>
        <template v-else>
          <div v-if="detail" class="segment-detail-meta">
            <span>所属文档：{{ detail.documentName || '—' }}</span>
            <span v-if="detail.titlePath">标题路径：{{ detail.titlePath }}</span>
            <span v-if="detail.tokenCount != null">约 {{ detail.tokenCount }} tokens</span>
            <span v-if="detail.charOffset != null">字符偏移：{{ detail.charOffset }}</span>
          </div>
          <pre class="segment-detail-content">{{ detail?.content }}</pre>
        </template>
      </div>

      <DialogFooter class="shrink-0">
        <Button variant="outline" @click="detailVisible = false">关闭</Button>
      </DialogFooter>
    </DialogContent>
  </Dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { Loader2 } from '@lucide/vue'
import HifyTable from '@/components/HifyTable.vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import {
  getSegmentDetail,
  getSegmentPage,
  type DocumentSegment,
  type DocumentSegmentDetail,
} from '@/api/knowledge'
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
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: var(--space-4) 24px 24px;
}

.segment-preview {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  font-size: 13px;
  line-height: 1.6;
  color: var(--color-text-2);
}

.segment-detail {
  min-height: 120px;
}

.segment-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
  min-height: 120px;
  color: var(--color-text-3);
  font-size: 13px;
}

.segment-detail-meta {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-4);
  margin-bottom: var(--space-3);
  font-size: 12px;
  color: var(--color-text-3);
}

.segment-detail-content {
  margin: 0;
  max-height: 56vh;
  overflow: auto;
  padding: var(--space-3);
  border-radius: var(--radius-md, 6px);
  background-color: var(--color-bg-secondary);
  font-family: var(--font-sans, inherit);
  font-size: 13px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
}

.text-secondary {
  color: var(--color-text-3);
}
</style>
