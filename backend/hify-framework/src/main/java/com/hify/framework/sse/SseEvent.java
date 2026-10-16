package com.hify.framework.sse;

/**
 * SSE 事件封装（前后端唯一协议，见 tech-solutions 1.4）。
 *
 * <p>事件类型：</p>
 * <table>
 *   <tr><th>event</th><th>data</th><th>时机</th></tr>
 *   <tr><td>{@code meta}</td><td>{@code {"messageId":..., "model":...}}</td><td>流开始前</td></tr>
 *   <tr><td>{@code reference}</td><td>{@code {"sources":[...]}}</td><td>检索完成后（RAG）</td></tr>
 *   <tr><td>{@code token}</td><td>{@code {"content":"增量文本"}}</td><td>每个增量 token</td></tr>
 *   <tr><td>{@code usage}</td><td>{@code {"promptTokens":..., "completionTokens":...}}</td><td>结束时</td></tr>
 *   <tr><td>{@code done}</td><td>无</td><td>正常结束</td></tr>
 *   <tr><td>{@code error}</td><td>{@code {"code":6000,"message":"..."}}</td><td>出错</td></tr>
 * </table>
 *
 * @param event 事件名
 * @param data  载荷（JSON 序列化；{@code done} 为 null）
 */
public record SseEvent(String event, Object data) {

    public static final String META = "meta";
    public static final String REFERENCE = "reference";
    public static final String TOKEN = "token";
    public static final String USAGE = "usage";
    public static final String DONE = "done";
    public static final String ERROR = "error";

    /** 自定义事件 */
    public static SseEvent of(String event, Object data) {
        return new SseEvent(event, data);
    }

    /** 流开始前的元信息 */
    public static SseEvent meta(Object data) {
        return of(META, data);
    }

    /** 引用溯源（RAG 检索结果） */
    public static SseEvent reference(Object data) {
        return of(REFERENCE, data);
    }

    /** 增量 token */
    public static SseEvent token(String content) {
        return of(TOKEN, new TokenPayload(content));
    }

    /** token 用量 */
    public static SseEvent usage(Object data) {
        return of(USAGE, data);
    }

    /** 正常结束（无载荷） */
    public static SseEvent done() {
        return of(DONE, null);
    }

    /** 出错 */
    public static SseEvent error(int code, String message) {
        return of(ERROR, new ErrorPayload(code, message));
    }

    /** {@code token} 事件载荷 */
    public record TokenPayload(String content) {
    }

    /** {@code error} 事件载荷 */
    public record ErrorPayload(int code, String message) {
    }
}
