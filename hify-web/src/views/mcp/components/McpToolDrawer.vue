<template>
  <Sheet v-model:open="visible">
    <!-- SheetContent 的基础宽度用的是 data-[side=right]:w-3/4（属性选择器优先级更高），
         覆盖宽度必须带上同样的变体前缀，否则会被压回 3/4 / max-w-sm -->
    <SheetContent
      side="right"
      class="flex flex-col gap-0 p-0 data-[side=right]:w-[min(720px,100vw)] data-[side=right]:sm:max-w-[720px]"
    >
      <SheetHeader class="shrink-0 border-b px-6 py-4">
        <SheetTitle>{{ title }}</SheetTitle>
        <SheetDescription class="sr-only">{{ title }}</SheetDescription>
      </SheetHeader>

      <div class="drawer-body">
        <div v-if="loading" class="drawer-loading">
          <Loader2 class="size-5 animate-spin" />
          <span>加载中…</span>
        </div>

        <template v-else>
          <Alert v-if="tools.length === 0">
            <Info class="size-4" />
            <AlertTitle>还没有工具清单</AlertTitle>
            <AlertDescription>
              点列表里的「同步」从服务器拉取，同步后这里会列出它暴露的所有工具。
            </AlertDescription>
          </Alert>
          <Alert v-else>
            <Info class="size-4" />
            <AlertTitle>工具开关</AlertTitle>
            <AlertDescription>
              屏蔽某个工具后，工作流将无法调用它（报 9010）；同步工具清单不会把它自动打开。
            </AlertDescription>
          </Alert>

          <div v-if="tools.length > 0" class="tool-list">
            <Collapsible
              v-for="tool in tools"
              :key="tool.id"
              :open="expanded.has(tool.id)"
              @update:open="(value: boolean) => toggleExpanded(tool.id, value)"
            >
              <div class="tool-row">
                <Switch
                  :model-value="tool.status === 'ENABLED'"
                  class="shrink-0"
                  @update:model-value="(v: boolean) => toggle(tool, v)"
                />
                <CollapsibleTrigger as-child>
                  <button type="button" class="tool-title-btn">
                    <ChevronRight
                      class="tool-chevron"
                      :class="{ 'rotate-90': expanded.has(tool.id) }"
                    />
                    <span class="tool-name">{{ tool.toolName }}</span>
                    <span v-if="tool.title" class="tool-title-text">{{ tool.title }}</span>
                    <Badge v-if="tool.status !== 'ENABLED'" variant="secondary" class="ml-2">
                      已屏蔽
                    </Badge>
                  </button>
                </CollapsibleTrigger>
              </div>

              <CollapsibleContent>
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
              </CollapsibleContent>
            </Collapsible>
          </div>
        </template>
      </div>
    </SheetContent>
  </Sheet>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ChevronRight, Info, Loader2 } from '@lucide/vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import { Switch } from '@/components/ui/switch'
import { notifySuccess } from '@/utils/notify'
import { changeMcpToolStatus, getMcpTools, type McpServer, type McpTool } from '@/api/mcp'

const emit = defineEmits<{ changed: [] }>()

const visible = ref(false)
const loading = ref(false)
const tools = ref<McpTool[]>([])
const expanded = ref(new Set<string>())
const server = ref<McpServer | null>(null)

const title = computed(() => (server.value ? `工具清单 · ${server.value.name}` : '工具清单'))

function open(row: McpServer) {
  server.value = row
  visible.value = true
  load()
}

async function load() {
  const current = server.value
  if (!current) return
  loading.value = true
  try {
    tools.value = await getMcpTools(current.id)
    // 默认全部折叠：服务器可能有几十个工具，展开着找起来更费劲
    expanded.value = new Set()
  } catch {
    tools.value = []
  } finally {
    loading.value = false
  }
}

function toggleExpanded(id: string, value: boolean) {
  const next = new Set(expanded.value)
  if (value) next.add(id)
  else next.delete(id)
  expanded.value = next
}

async function toggle(tool: McpTool, value: boolean) {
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
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 0 24px 24px;
}

.drawer-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
  min-height: 200px;
  color: var(--color-text-3);
  font-size: 13px;
}

.tool-list {
  margin-top: var(--space-3);
  border-top: 1px solid var(--color-border);
}

.tool-row {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.tool-title-btn {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex: 1;
  min-width: 0;
  padding: 10px 0;
  border: none;
  background: transparent;
  color: var(--color-text-1);
  font-size: 13px;
  text-align: left;
  cursor: pointer;
}

.tool-chevron {
  width: 16px;
  height: 16px;
  flex-shrink: 0;
  color: var(--color-text-4);
  transition: transform 0.15s ease;
}

.tool-name {
  font-family: var(--font-mono, monospace);
  font-weight: 500;
}

.tool-title-text {
  color: var(--color-text-3);
  font-size: 12px;
}

.tool-detail {
  padding: 4px 0 16px 28px;
}

.tool-desc {
  margin: 0 0 var(--space-2);
  font-size: 13px;
  line-height: 1.6;
}

.tool-desc-empty {
  color: var(--color-text-3);
  font-size: 12px;
}

.tool-section-title {
  font-size: 12px;
  font-weight: 600;
  color: var(--color-text-3);
  margin: var(--space-3) 0 var(--space-1);
}

.tool-json {
  margin: 0;
  padding: var(--space-2) var(--space-3);
  background: var(--color-bg-secondary);
  border-radius: 4px;
  font-family: var(--font-mono, monospace);
  font-size: 12px;
  line-height: 1.6;
  max-height: 320px;
  overflow: auto;
}

.tool-meta {
  margin-top: var(--space-3);
  color: var(--color-text-3);
  font-size: 12px;
}
</style>
