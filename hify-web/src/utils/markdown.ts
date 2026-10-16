import DOMPurify from 'dompurify'
import MarkdownIt from 'markdown-it'

/**
 * Markdown 渲染（助手消息）。
 *
 * <p>安全：模型输出属于不可信内容，渲染前必须消毒。
 * 双保险——`html: false` 让 markdown-it 把原始 HTML 当纯文本转义，
 * 再经 DOMPurify 过滤（挡住 javascript: 等危险 URL），结果才交给 v-html。</p>
 */
const md = new MarkdownIt({
  html: false,
  linkify: true, // 裸链接自动成链
  breaks: true, // 聊天场景：单个换行即换行
})

// 外链新窗口打开，避免接管当前页面
const defaultLinkOpen =
  md.renderer.rules.link_open ??
  ((tokens, idx, options, _env, self) => self.renderToken(tokens, idx, options))

md.renderer.rules.link_open = (tokens, idx, options, env, self) => {
  tokens[idx].attrSet('target', '_blank')
  tokens[idx].attrSet('rel', 'noopener noreferrer')
  return defaultLinkOpen(tokens, idx, options, env, self)
}

/**
 * 渲染并消毒为可安全 v-html 的 HTML 字符串。
 *
 * @param citeIndexes RAG 引用编号白名单：传入时把正文里的 [n] 包成可点击角标
 *                    （仅当 n 在白名单内——避免误伤代码块/链接里恰好长成 [1] 的文本，
 *                    也保证模型编造出的越界编号 [9] 不会被渲染成可点角标）
 */
export function renderMarkdown(content: string, citeIndexes?: number[]): string {
  let html = md.render(content ?? '')
  if (citeIndexes?.length) {
    html = linkCitations(html, citeIndexes)
  }
  return DOMPurify.sanitize(html, {
    // DOMPurify 默认白名单不含 target，需显式放行（href 的危险协议仍会被过滤）
    ADD_ATTR: ['target'],
  })
}

/** 把回答里的 [n] 包成角标（点击由 MarkdownContent 事件委托捕获，读 data-ref） */
function linkCitations(html: string, indexes: number[]): string {
  const valid = new Set(indexes)
  return html.replace(/\[(\d{1,2})\]/g, (whole, num: string) =>
    valid.has(Number(num)) ? `<sup class="cite-ref" data-ref="${num}">[${num}]</sup>` : whole,
  )
}
