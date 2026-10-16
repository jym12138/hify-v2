package com.hify.common.result;

import lombok.Data;

/**
 * 统一返回结构。
 *
 * <p>所有 HTTP 接口一律返回 {@code Result<T>}；流式接口（SSE）例外，直接返回 {@code SseEmitter}，不走 Result 包装。</p>
 *
 * @param <T> 业务数据类型
 */
@Data
public class Result<T> {

    /** 成功状态码 */
    public static final Integer SUCCESS = 200;

    /** 状态码：200 成功，非 200 为错误码（分段见 code-organization §8.5） */
    private Integer code;

    /** 提示信息：成功固定 "success"，失败为错误描述 */
    private String message;

    /** 业务数据，无数据时为 null */
    private T data;

    /** 成功：携带数据 */
    public static <T> Result<T> ok(T data) {
        Result<T> r = new Result<>();
        r.code = SUCCESS;
        r.message = "success";
        r.data = data;
        return r;
    }

    /** 成功：无数据 */
    public static <T> Result<T> ok() {
        return ok(null);
    }

    /** 失败：携带错误码与错误描述 */
    public static <T> Result<T> fail(Integer code, String message) {
        Result<T> r = new Result<>();
        r.code = code;
        r.message = message;
        return r;
    }
}
