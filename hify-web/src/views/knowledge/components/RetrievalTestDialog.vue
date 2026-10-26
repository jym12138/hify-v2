<template>
  <Dialog v-model:open="visible">
    <DialogContent
      class="flex max-h-[calc(100vh-4rem)] w-[820px] max-w-[calc(100vw-2rem)] flex-col overflow-hidden sm:max-w-[820px]"
    >
      <DialogHeader class="shrink-0">
        <DialogTitle>{{ kb ? `检索测试 · ${kb.name}` : '检索测试' }}</DialogTitle>
        <DialogDescription class="sr-only">检索测试</DialogDescription>
      </DialogHeader>

      <div class="min-h-0 flex-1 overflow-y-auto pr-1">
        <!-- 查询条件 -->
        <div class="query-form">
          <label class="query-label">查询内容</label>
          <div class="query-control">
            <Textarea
              v-model="query"
              class="min-h-[56px]"
              maxlength="500"
              placeholder="输入一个用户可能问的问题，如「安装前需要确认什么」"
              @keyup.ctrl.enter="handleSearch"
            />
            <div class="form-counter">{{ query.length }} / 500</div>
          </div>
        </div>

        <div class="query-form">
          <label class="query-label">检索参数</label>
          <div class="param-row">
            <span class="param-label">Top-K</span>
            <HifyNumberInput v-model="topK" :min="1" :max="20" class="w-24" />
            <span class="param-label">相似度阈值</span>
            <HifyNumberInput
              v-model="threshold"
              :min="0"
              :max="1"
              :step="0.05"
              :precision="2"
              class="w-24"
            />
            <span class="param-label">每文档上限</span>
            <HifyNumberInput v-model="perDocumentLimit" :min="0" :max="10" class="w-24" />
            <span class="param-tip">0 = 不按文档去重</span>
          </div>
        </div>

        <div class="search-bar">
          <Button :disabled="loading" @click="handleSearch">
            <Loader2 v-if="loading" class="size-4 animate-spin" />
            检索
          </Button>
          <span v-if="searched && !loading" class="search-summary">
            命中 {{ hits.length }} 条 · 耗时 {{ elapsed }} ms
          </span>
        </div>

        <!-- 结果 -->
        <div class="result-area">
          <HifyEmpty
            v-if="!searched"
            description="尚未检索。默认参数取自该知识库配置，可临时调参对比召回效果。"
          />
          <HifyEmpty
            v-else-if="!hits.length"
            description="无命中：可降低相似度阈值、换更贴近文档的措辞，或确认文档已解析成功"
          />
          <div v-else class="hit-list">
            <div v-for="(hit, index) in hits" :key="hit.segmentId" class="hit-item">
              <div class="hit-head">
                <span class="hit-index">[{{ index + 1 }}]</span>
                <span class="hit-doc">{{ hit.documentName || '未知文档' }}</span>
                <span v-if="hit.titlePath" class="hit-path">{{ hit.titlePath }}</span>
                <span class="hit-chunk">#{{ hit.chunkIndex }}</span>
                <Badge :variant="scoreBadgeVariant(hit.score)">
                  相似度 {{ hit.score.toFixed(4) }}
                </Badge>
              </div>
              <Progress
                :model-value="Math.round(Math.max(0, Math.min(1, hit.score)) * 100)"
                class="hit-progress"
              />
              <div class="hit-content">{{ hit.content }}</div>
            </div>
          </div>
        </div>
      </div>

      <DialogFooter class="shrink-0">
        <Button variant="outline" @click="visible = false">关闭</Button>
      </DialogFooter>
    </DialogContent>
  </Dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { Loader2 } from '@lucide/vue'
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
import { Progress } from '@/components/ui/progress'
import { Textarea } from '@/components/ui/textarea'
import HifyEmpty from '@/components/HifyEmpty.vue'
import HifyNumberInput from '@/components/hify-form/HifyNumberInput.vue'
import { searchKnowledge, type KnowledgeBase, type RetrievalHit } from '@/api/knowledge'
import { notifyWarning } from '@/utils/notify'

interface Props {
  kb: KnowledgeBase | null
}

const props = defineProps<Props>()
const visible = defineModel<boolean>({ default: false })

const query = ref('')
const topK = ref(5)
const threshold = ref(0.5)
const perDocumentLimit = ref(2)

const loading = ref(false)
const searched = ref(false)
const hits = ref<RetrievalHit[]>([])
const elapsed = ref(0)

// 每次打开重置：参数默认取该知识库的配置，结果清空
watch(visible, (open) => {
  if (!open) return
  query.value = ''
  hits.value = []
  searched.value = false
  elapsed.value = 0
  topK.value = props.kb?.topK ?? 5
  threshold.value = props.kb?.threshold ?? 0.5
  perDocumentLimit.value = 2
})

async function handleSearch() {
  if (!props.kb) return
  const text = query.value.trim()
  if (!text) {
    notifyWarning('请输入查询内容')
    return
  }

  loading.value = true
  const startedAt = performance.now()
  try {
    hits.value = await searchKnowledge({
      query: text,
      kbIds: [props.kb.id],
      topK: topK.value,
      threshold: threshold.value,
      perDocumentLimit: perDocumentLimit.value,
    })
    searched.value = true
    elapsed.value = Math.round(performance.now() - startedAt)
  } catch {
    // 失败提示已由 request 拦截器统一处理，保持上一次结果不动
  } finally {
    loading.value = false
  }
}

/** 相似度配色：≥0.6 绿、≥0.4 蓝、其余灰（doubao embedding 分数整体偏低，阈值仅供参考） */
function scoreBadgeVariant(score: number): 'success' | 'info' | 'secondary' {
  if (score >= 0.6) return 'success'
  if (score >= 0.4) return 'info'
  return 'secondary'
}
</script>

<style scoped>
.query-form {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
}

.query-label {
  flex-shrink: 0;
  width: 82px;
  padding-top: 6px;
  font-size: 13px;
  color: var(--color-text-2);
  text-align: right;
}

.query-control {
  flex: 1;
  min-width: 0;
}

.form-counter {
  margin-top: 4px;
  color: var(--color-text-4);
  font-size: 12px;
  text-align: right;
}

.param-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-2);
  padding-top: 2px;
}

.param-label {
  font-size: 13px;
  color: var(--color-text-2);
}

.param-tip {
  font-size: 12px;
  color: var(--color-text-3);
}

.search-bar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
  padding-left: 82px;
}

.search-summary {
  font-size: 12px;
  color: var(--color-text-3);
}

.result-area {
  min-height: 200px;
  max-height: 52vh;
  overflow-y: auto;
}

.hit-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.hit-item {
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md, 6px);
  background-color: var(--color-surface);
}

.hit-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: 6px;
  font-size: 13px;
}

.hit-index {
  font-weight: 600;
  color: var(--color-primary);
}

.hit-doc {
  font-weight: 500;
  color: var(--color-text-1);
}

.hit-path,
.hit-chunk {
  font-size: 12px;
  color: var(--color-text-3);
}

.hit-progress {
  margin-bottom: var(--space-2);
  height: 4px;
}

.hit-content {
  font-size: 13px;
  line-height: 1.75;
  color: var(--color-text-2);
  white-space: pre-wrap;
  word-break: break-word;
}
</style>
