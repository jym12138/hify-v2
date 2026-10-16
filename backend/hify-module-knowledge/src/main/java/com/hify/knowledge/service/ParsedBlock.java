package com.hify.knowledge.service;

/**
 * 文档解析的统一中间格式（三种解析器都产出本类型，见 tech-solutions §3.2）。
 *
 * @param text         块文本（已按解析器语义切分：标题 / 段落 / 表格行 / 页）
 * @param headingLevel 标题层级（0 表示正文，1~6 表示一~六级标题）
 * @param titlePath    标题路径（如 "报销制度/差旅费"；正文块继承当前标题路径）
 * @param pageOrOffset 页码（PDF）或块序号（docx/md/txt），供溯源展示
 */
public record ParsedBlock(String text, int headingLevel, String titlePath, int pageOrOffset) {
}
