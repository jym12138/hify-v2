<template>
  <el-drawer v-model="visible" :title="title" size="720px" @open="load">
    <div v-loading="loading" class="drawer-body">
      <el-alert
        v-if="tools.length === 0 && !loading"
        type="info"
        :closable="false"
        show-icon
        title="还没有工具清单。点列表里的「同步」从服务器拉取，同步后这里会列出它暴露的所有工具。"
      />
      <el-alert
        v-else-if="tools.length > 0"
        type="info"
        :closable="false"
        show-icon
        title="屏蔽某个工具后，工作流将无法调用它（报 9010）；同步工具清单不会把它自动打开。"
      />

      <el-collapse v-if="tools.length > 0" v-model="expanded" class="tool-list">
        <el-collapse-item v-for="tool in tools" :key="tool.id" :name="tool.id">
          <template #title>
            <div class="tool-title">
              <el-switch
                :model-value="tool.status === 'ENABLED'"
                size="small"
                @click.stop
                @change="(v: boolean | string | number) => toggle(tool, v)"
              />
              <span class="tool-name">{{ tool.toolName }}</span>
              <span v-if="tool.title" class="tool-title-text">{{ tool.title }}</span>
              <el-tag v-if="tool.status !== 'ENABLED'" type="info" size="small">已屏蔽</el-tag>
            </div>
          </template>

          <div class="tool-detail">
            <p v-if="tool.description" class="tool-desc">{{ tool.description }}</p>
            <p v-else class="tool-desc tool-desc-empty">（服务器未提供描述）</p>

            <div class="tool-section-title">入参 Schema</div>
            <pre v-if="tool.inputSchema" class="tool-json">{{ pretty(tool.inputSchema) }}</pre>
            <p v-else class="tool-desc tool-desc-empty">（服务器未提供入参 Schema）</p>

            <template v-if="tool.outputSchema">
              <div class="tool-section-title">出参 Schema</div>
              <pre class="tool-json">{{ pretty(tool.outputSchema) }}</pre>
            </template>

            <div class="tool-meta">最近同步：{{ tool.syncTime || '—' }}</div>
          </div>
        </el-collapse-item>
      </el-collapse>
    </div>
  </el-drawer>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { notifySuccess } from '@/utils/notify'
import { changeMcpToolStatus, getMcpTools, type McpServer, type McpTool } from '@/api/mcp'

const emit = defineEmits<{ changed: [] }>()

const visible = ref(false)
const loading = ref(false)
const tools = ref<McpTool[]>([])
const expanded = ref<string[]>([])
const server = ref<McpServer | null>(null)

const title = computed(() => (server.value ? `工具清单 · ${server.value.name}` : '工具清单'))

function open(row: McpServer) {
  server.value = row
  visible.value = true
}

async function load() {
  const current = server.value
  if (!current) return
  loading.value = true
  try {
    tools.value = await getMcpTools(current.id)
    // 默认全部折叠：服务器可能有几十个工具，展开着找起来更费劲
    expanded.value = []
  } catch {
    tools.value = []
  } finally {
    loading.value = false
  }
}

async function toggle(tool: McpTool, value: boolean | string | number) {
  const target = value ? 'ENABLED' : 'DISABLED'
  await changeMcpToolStatus(tool.id, target)
  tool.status = target
  notifySuccess(target === 'ENABLED' ? `已启用 ${tool.toolName}` : `已屏蔽 ${tool.toolName}`)
  // 让父页面的「工具数」列跟着更新
  emit('changed')
}

function pretty(value: Record<string, any>): string {
  return JSON.stringify(value, null, 2)
}

defineExpose({ open })
</script>

<style scoped>
.drawer-body {
  min-height: 200px;
}

.tool-list {
  margin-top: var(--space-3);
  border-top: none;
}

.tool-title {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
}

.tool-name {
  font-family: var(--font-mono, monospace);
  font-weight: 500;
}

.tool-title-text {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.tool-detail {
  padding-left: var(--space-3);
}

.tool-desc {
  margin: 0 0 var(--space-2);
  line-height: 1.6;
}

.tool-desc-empty {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.tool-section-title {
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-secondary);
  margin: var(--space-3) 0 var(--space-1);
}

.tool-json {
  margin: 0;
  padding: var(--space-2) var(--space-3);
  background: var(--el-fill-color-light);
  border-radius: 4px;
  font-family: var(--font-mono, monospace);
  font-size: 12px;
  line-height: 1.6;
  max-height: 320px;
  overflow: auto;
}

.tool-meta {
  margin-top: var(--space-3);
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
