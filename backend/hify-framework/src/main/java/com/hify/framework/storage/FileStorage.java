package com.hify.framework.storage;

import java.io.InputStream;

/**
 * 文件存储抽象（首版本地磁盘，见 CLAUDE.md 技术栈：不上 MinIO）。
 *
 * <p>业务模块只依赖本接口，落盘实现（本地磁盘 / 后续对象存储）可替换。
 * 实现约定：<b>调用方传原始文件名仅供取扩展名</b>，实际落盘名由实现生成（UUID），
 * 原始文件名由业务侧自行入库展示，避免路径穿越与重名覆盖。</p>
 */
public interface FileStorage {

    /**
     * 保存文件。
     *
     * @param in               文件内容流（调用方负责关闭）
     * @param originalFilename 原始文件名（仅用于取扩展名）
     * @param subDir           业务子目录（如 knowledge），仅允许字母数字与 - _
     * @return 存储结果（相对路径 + 字节数）
     */
    StoredFile store(InputStream in, String originalFilename, String subDir);

    /**
     * 打开文件流（调用方负责关闭）。
     *
     * @param relativePath {@link #store} 返回的相对路径
     * @throws FileStorageException 文件不存在或路径非法
     */
    InputStream open(String relativePath);

    /** 删除文件（不存在视为成功，best-effort） */
    void delete(String relativePath);
}
