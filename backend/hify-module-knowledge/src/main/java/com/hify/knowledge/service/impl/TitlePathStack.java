package com.hify.knowledge.service.impl;

import java.util.ArrayList;
import java.util.List;

/**
 * 标题路径栈（解析器内部用）：按标题层级维护 "第二章/2.1 概述" 形式的路径。
 */
final class TitlePathStack {

    private final List<String> titles = new ArrayList<>();

    /** 压入某层级标题，自动丢弃更深层级的旧标题 */
    void push(int level, String title) {
        while (titles.size() >= level) {
            titles.remove(titles.size() - 1);
        }
        titles.add(title);
    }

    /** 当前标题路径；无标题时返回空串 */
    String path() {
        return String.join("/", titles);
    }
}
