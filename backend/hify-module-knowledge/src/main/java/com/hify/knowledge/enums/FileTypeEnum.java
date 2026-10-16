package com.hify.knowledge.enums;

import java.util.Locale;

/**
 * 支持的文档格式（按扩展名判定，浏览器 MIME 不可靠）。
 */
public enum FileTypeEnum {

    /** Word（POI XWPF 解析） */
    DOCX("docx"),

    /** PDF（PDFBox 解析，扫描件无文本层不支持） */
    PDF("pdf"),

    /** Markdown（flexmark 解析） */
    MARKDOWN("md"),

    /** 纯文本 */
    TEXT("txt");

    private final String extension;

    FileTypeEnum(String extension) {
        this.extension = extension;
    }

    public String getExtension() {
        return extension;
    }

    /** 按文件名扩展名匹配（大小写不敏感）；不支持返回 null */
    public static FileTypeEnum fromFileName(String fileName) {
        if (fileName == null) {
            return null;
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return null;
        }
        String ext = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        for (FileTypeEnum type : values()) {
            if (type.extension.equals(ext)) {
                return type;
            }
        }
        return null;
    }

    /** 白名单提示文案（错误信息用） */
    public static String supportedExtensions() {
        StringBuilder sb = new StringBuilder();
        for (FileTypeEnum type : values()) {
            if (!sb.isEmpty()) {
                sb.append(" / ");
            }
            sb.append(type.extension);
        }
        return sb.toString();
    }
}
