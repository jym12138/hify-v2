package com.hify.framework.storage;

/**
 * 存储结果。
 *
 * @param relativePath 相对存储根的路径（正斜杠分隔，跨平台可直接入库展示）
 * @param size         实际落盘字节数
 */
public record StoredFile(String relativePath, long size) {
}
