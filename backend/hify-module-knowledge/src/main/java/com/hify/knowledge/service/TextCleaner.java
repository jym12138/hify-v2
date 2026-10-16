package com.hify.knowledge.service;

/**
 * 文本清洗（tech-solutions §3.3）：去噪 + 归一化，规则可插拔。
 */
public interface TextCleaner {

    /** 清洗单块文本（去控制/零宽字符、归一化空白、折叠空行、去页码与重复页眉行） */
    String clean(String text);
}
