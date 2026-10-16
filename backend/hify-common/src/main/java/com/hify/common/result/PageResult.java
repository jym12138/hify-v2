package com.hify.common.result;

import lombok.Data;

import java.util.Collections;
import java.util.List;

/**
 * 统一分页返回结构。分页接口返回 {@code Result<PageResult<T>>}。
 *
 * @param <T> 列表元素类型（VO）
 */
@Data
public class PageResult<T> {

    /** 当前页数据（空页返回空列表，不返回 null） */
    private List<T> list;

    /** 总条数 */
    private long total;

    /** 当前页码（从 1 起） */
    private long page;

    /** 每页条数 */
    private long pageSize;

    /** 构造分页结果 */
    public static <T> PageResult<T> of(List<T> list, long total, long page, long pageSize) {
        PageResult<T> r = new PageResult<>();
        r.list = list;
        r.total = total;
        r.page = page;
        r.pageSize = pageSize;
        return r;
    }

    /** 空页（约定：list 返回 []，total 返回 0） */
    public static <T> PageResult<T> empty(long page, long pageSize) {
        return of(Collections.emptyList(), 0L, page, pageSize);
    }
}
