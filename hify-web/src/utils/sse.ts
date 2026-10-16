/**
 * SSE 客户端封装（tech-solutions 1.4）：对话用 POST，EventSource 只支持 GET 且无法带请求头，
 * 故用 fetch + ReadableStream 逐行解析 SSE 帧。
 *
 * 帧格式：
 *   event:token
 *   data:{"content":"..."}
 *   （空行分隔）
 */

export interface SseHandlers {
  /** meta：{"conversationId":"...","model":"...","ragEnabled":bool}（流开始前） */
  onMeta?: (data: Record<string, unknown>) => void
  /**
   * reference：RAG 检索结果（meta 之后、首个 token 之前）。
   * {"sources":[{"index":1,"segmentId":"...","documentName":"...","titlePath":"...","score":0.87}],
   *  "degraded":true,"reason":"知识库检索失败"}（degraded 仅在检索失败降级时出现）
   */
  onReference?: (data: Record<string, unknown>) => void
  /**
   * node_started：工作流型应用的节点开始执行。
   * {"instanceId":"...","nodeId":"llm_1","nodeType":"llm","status":"RUNNING"}
   */
  onNodeStarted?: (data: Record<string, unknown>) => void
  /**
   * node_finished：工作流型应用的节点结束（含 SKIPPED / CANCELLED）。
   * {"instanceId":"...","nodeId":"llm_1","nodeType":"llm","status":"SUCCESS","errorMsg":null,"endTime":"..."}
   * 不带 output（节点输出可能很大），要看明细走「运行详情」抽屉。
   */
  onNodeFinished?: (data: Record<string, unknown>) => void
  /** token：{"content":"增量文本"} */
  onToken?: (content: string) => void
  /** usage：{"promptTokens":n,"completionTokens":n,"totalTokens":n} */
  onUsage?: (data: Record<string, unknown>) => void
  /** done：正常结束 */
  onDone?: () => void
  /** error：{"code":n,"message":"..."} */
  onError?: (code: number, message: string) => void
}

/**
 * 工作流运行事件（对应后端 WorkflowSseRegistry 的协议）。
 * 画布靠 node_started / node_finished 实时染色，订阅瞬间的 snapshot 负责补齐错过的部分。
 */
export interface WorkflowSseHandlers {
  /** snapshot：订阅那一刻的完整状态（实例 + 各节点），每次订阅必收到一条 */
  onSnapshot?: (data: Record<string, unknown>) => void
  /** node_started：某节点开始执行 */
  onNodeStarted?: (data: Record<string, unknown>) => void
  /** node_finished：某节点结束（含 SKIPPED） */
  onNodeFinished?: (data: Record<string, unknown>) => void
  /** instance_finished：整次运行结束（SUCCESS / FAILED） */
  onInstanceFinished?: (data: Record<string, unknown>) => void
}

/** SSE 流式请求错误（HTTP 层失败/流中断） */
export class SseRequestError extends Error {
  constructor(
    message: string,
    /** HTTP 状态码；流中途断连时为 0 */
    readonly status: number,
  ) {
    super(message)
    this.name = 'SseRequestError'
  }
}

/** 帧分发器：事件名 + 已解析的载荷（解析失败时为原始字符串） */
type SseDispatcher = (eventName: string, payload: unknown) => void

/**
 * 发起 SSE 请求并校验响应。
 *
 * <p>sa-token 走请求头，所以只能用 fetch 而不是原生 {@code EventSource}。</p>
 */
async function openSse(url: string, init: RequestInit): Promise<Response> {
  const token = localStorage.getItem('hify_token')
  const response = await fetch(`/api${url}`, {
    ...init,
    headers: {
      ...init.headers,
      ...(token ? { satoken: token } : {}),
    },
  })

  if (!response.ok || !response.body) {
    throw new SseRequestError(await readErrorMessage(response, `请求失败（HTTP ${response.status}）`), response.status)
  }

  // 后端一律返回 HTTP 200，错误码在 body 里：预检失败（应用未绑定工作流 6007、工作流未发布 6008、
  // 未配置模型 6003 …）走的是 GlobalExceptionHandler 的 Result JSON，而不是事件流。
  // 不查 content-type 的话，这些失败会静默变成「什么都没发生」——一个 data: 行都没有，前端无从察觉。
  const contentType = response.headers.get('content-type') ?? ''
  if (!contentType.includes('text/event-stream')) {
    throw new SseRequestError(await readErrorMessage(response, '服务端未返回事件流'), response.status)
  }
  return response
}

/** 从响应体里读出后端 Result 的 message（读不出就保留兜底文案） */
async function readErrorMessage(response: Response, fallback: string): Promise<string> {
  try {
    const result = await response.json()
    if (result?.message) return result.message as string
  } catch {
    // 保留兜底文案
  }
  return fallback
}

/**
 * 读取 SSE 流并按帧分发。{@link postSse} 与 {@link getSse} 共用这段解析。
 *
 * @param signal AbortSignal：中止时静默返回（调用方主动停止，不是错误）
 */
async function consumeSse(response: Response, dispatch: SseDispatcher, signal?: AbortSignal): Promise<void> {
  const reader = response.body!.getReader()
  const decoder = new TextDecoder('utf-8')
  // SSE 帧缓冲：按行累积，空行触发一次事件分发
  let buffer = ''
  let eventName = ''
  let dataLines: string[] = []

  const flush = () => {
    if (!eventName && dataLines.length === 0) return
    const raw = dataLines.join('\n')
    let payload: unknown = null
    if (raw) {
      try {
        payload = JSON.parse(raw)
      } catch {
        payload = raw
      }
    }
    dispatch(eventName, payload)
    eventName = ''
    dataLines = []
  }

  const consumeLine = (line: string) => {
    if (line === '') {
      flush()
    } else if (line.startsWith('event:')) {
      eventName = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice(5).trimStart())
    }
    // 其余字段（id/retry/注释）忽略
  }

  try {
    for (;;) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      // 按行处理（兼容 \n / \r\n）
      const lines = buffer.split(/\r?\n/)
      buffer = lines.pop() ?? ''
      lines.forEach(consumeLine)
    }
    // 流结束但缓冲里可能还有未分发的事件
    if (buffer !== '') {
      buffer.split(/\r?\n/).forEach(consumeLine)
    }
    flush()
  } catch (e) {
    if (signal?.aborted) {
      return // 用户主动停止：静默结束
    }
    throw e instanceof SseRequestError ? e : new SseRequestError(e instanceof Error ? e.message : 'SSE 流中断', 0)
  } finally {
    reader.releaseLock()
  }
}

/**
 * POST 发起 SSE 流并按事件类型回调（对话用）。
 *
 * @param signal AbortSignal：用于「停止生成」时中止请求（后端捕获断连后取消上游读取）
 * @returns 流正常结束（done）或中止时 resolve；error 事件回调后 resolve（错误已交回调处理）
 * @throws SseRequestError HTTP 非 2xx / 网络失败 / 流意外中断
 */
export async function postSse(url: string, body: unknown, handlers: SseHandlers, signal?: AbortSignal): Promise<void> {
  const response = await openSse(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
    signal,
  })

  return consumeSse(
    response,
    (eventName, payload) => {
      switch (eventName) {
        case 'meta':
          handlers.onMeta?.(payload as Record<string, unknown>)
          break
        case 'reference':
          handlers.onReference?.(payload as Record<string, unknown>)
          break
        case 'node_started':
          handlers.onNodeStarted?.(payload as Record<string, unknown>)
          break
        case 'node_finished':
          handlers.onNodeFinished?.(payload as Record<string, unknown>)
          break
        case 'token':
          handlers.onToken?.((payload as { content?: string })?.content ?? '')
          break
        case 'usage':
          handlers.onUsage?.(payload as Record<string, unknown>)
          break
        case 'done':
          handlers.onDone?.()
          break
        case 'error': {
          const p = (payload ?? {}) as { code?: number; message?: string }
          handlers.onError?.(p.code ?? 0, p.message ?? '模型流式输出出错')
          break
        }
        default:
          break
      }
    },
    signal,
  )
}

/**
 * GET 发起 SSE 流并按事件类型回调（工作流运行事件用）。
 *
 * <p>后端的 events 接口是 GET，而 sa-token 走请求头——原生 {@code EventSource} 带不了请求头，
 * 所以同样走 fetch 流式读取。{@code ping} 心跳不需要处理，它只是为了不被代理掐连接。</p>
 *
 * @throws SseRequestError HTTP 非 2xx / 网络失败 / 流意外中断
 */
export async function getSse(url: string, handlers: WorkflowSseHandlers, signal?: AbortSignal): Promise<void> {
  const response = await openSse(url, { method: 'GET', headers: { Accept: 'text/event-stream' }, signal })

  // 后端一律返回 HTTP 200（错误码在 body 里），所以「实例不存在」这类错误会以一个普通 JSON 响应
  // 到达这里——它没有 data: 行，解析不出任何事件。协议保证订阅必先推一条 snapshot，
  // 因此「一条都没收到」可以确定是失败，而不是「运行确实没有事件」。
  let sawSnapshot = false

  await consumeSse(
    response,
    (eventName, payload) => {
      const data = payload as Record<string, unknown>
      switch (eventName) {
        case 'snapshot':
          sawSnapshot = true
          handlers.onSnapshot?.(data)
          break
        case 'node_started':
          handlers.onNodeStarted?.(data)
          break
        case 'node_finished':
          handlers.onNodeFinished?.(data)
          break
        case 'instance_finished':
          handlers.onInstanceFinished?.(data)
          break
        default:
          break
      }
    },
    signal,
  )

  if (!sawSnapshot && !signal?.aborted) {
    throw new SseRequestError('未收到运行快照：实例可能不存在，或事件流被中断', 0)
  }
}
