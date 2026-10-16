<template>
  <el-dialog
    v-model="visible"
    :title="kb ? `检索测试 · ${kb.name}` : '检索测试'"
    width="820px"
    align-center
    :close-on-click-modal="false"
  >
    <!-- 查询条件 -->
    <el-form label-width="110px">
      <el-form-item label="查询内容">
        <el-input
          v-model="query"
          type="textarea"
          :rows="2"
          maxlength="500"
          show-word-limit
          placeholder="输入一个用户可能问的问题，如「安装前需要确认什么」"
          @keyup.ctrl.enter="handleSearch"
        />
      </el-form-item>
      <el-form-item label="检索参数">
        <div class="param-row">
          <span class="param-label">Top-K</span>
          <el-input-number v-model="topK" :min="1" :max="20" size="small" />
          <span class="param-label">相似度阈值</span>
          <el-input-number
            v-model="threshold"
            :min="0"
            :max="1"
            :step="0.05"
            :precision="2"
            size="small"
          />
          <span class="param-label">每文档上限</span>
          <el-input-number v-model="perDocumentLimit" :min="0" :max="10" size="small" />
          <span class="param-tip">0 = 不按文档去重</span>
        </div>
      </el-form-item>
    </el-form>

    <div class="search-bar">
      <el-button type="primary" :loading="loading" @click="handleSearch">检索</el-button>
      <span v-if="searched && !loading" class="search-summary">
        命中 {{ hits.length }} 条 · 耗时 {{ elapsed }} ms
      </span>
    </div>

    <!-- 结果 -->
    <div v-loading="loading" class="result-area">
      <el-empty
        v-if="!searched"
        description="尚未检索。默认参数取自该知识库配置，可临时调参对比召回效果。"
        :image-size="70"
      />
      <el-empty
        v-else-if="!hits.length"
        description="无命中：可降低相似度阈值、换更贴近文档的措辞，或确认文档已解析成功"
        :image-size="70"
      />
      <div v-else class="hit-list">
        <div v-for="(hit, index) in hits" :key="hit.segmentId" class="hit-item">
          <div class="hit-head">
            <span class="hit-index">[{{ index + 1 }}]</span>
            <span class="hit-doc">{{ hit.documentName || '未知文档' }}</span>
            <span v-if="hit.titlePath" class="hit-path">{{ hit.titlePath }}</span>
            <span class="hit-chunk">#{{ hit.chunkIndex }}</span>
            <el-tag size="small" :type="scoreTagType(hit.score)">相似度 {{ hit.score.toFixed(4) }}</el-tag>
          </div>
          <el-progress
            :percentage="Math.round(Math.max(0, Math.min(1, hit.score)) * 100)"
            :show-text="false"
            :stroke-width="4"
            class="hit-progress"
          />
          <div class="hit-content">{{ hit.content }}</div>
        </div>
      </div>
    </div>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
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
function scoreTagType(score: number): 'success' | 'primary' | 'info' {
  if (score >= 0.6) return 'success'
  if (score >= 0.4) return 'primary'
  return 'info'
}
</script>

<style scoped>
.param-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.param-label {
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.param-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.search-bar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
}

.search-summary {
  font-size: 12px;
  color: var(--el-text-color-secondary);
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
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--radius-md, 6px);
  background-color: var(--el-fill-color-blank);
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
  font-weight: var(--font-weight-semibold, 600);
  color: var(--el-color-primary);
}

.hit-doc {
  font-weight: var(--font-weight-medium, 500);
  color: var(--color-text-1, var(--el-text-color-primary));
}

.hit-path,
.hit-chunk {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.hit-progress {
  margin-bottom: var(--space-2);
}

.hit-content {
  font-size: 13px;
  line-height: 1.75;
  color: var(--el-text-color-regular);
  white-space: pre-wrap;
  word-break: break-word;
}
</style>
