package com.hify.framework.storage;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 本地磁盘存储实现：{@code {root}/{subDir}/{yyyy-MM}/{uuid}.{ext}}。
 *
 * <p>安全约定（防路径穿越 / 重名覆盖 / 非法目录）：</p>
 * <ul>
 *   <li>落盘文件名一律用 UUID 生成，<b>不使用用户原始文件名</b>（原始名仅取扩展名）；</li>
 *   <li>扩展名白名单化：只保留字母数字、长度 ≤ 10，其余丢弃；</li>
 *   <li>subDir 只允许 {@code [a-z0-9_-]}，长度 ≤ 32；</li>
 *   <li>最终路径 {@code normalize()} 后必须仍在存储根内，否则拒绝。</li>
 * </ul>
 *
 * <p>存储根由 {@code hify.storage.local.root} 配置（默认 {@code ./data/files}，生产映射 volume）。</p>
 */
@Slf4j
@Component
public class LocalFileStorage implements FileStorage {

    private static final Pattern SUB_DIR_PATTERN = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final Pattern EXT_PATTERN = Pattern.compile("[A-Za-z0-9]{1,10}");
    private static final DateTimeFormatter MONTH_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM");

    private final Path root;

    public LocalFileStorage(@Value("${hify.storage.local.root:./data/files}") String rootDir) {
        this.root = Paths.get(rootDir).toAbsolutePath().normalize();
        log.info("本地文件存储根目录: {}", this.root);
    }

    @Override
    public StoredFile store(InputStream in, String originalFilename, String subDir) {
        if (!SUB_DIR_PATTERN.matcher(subDir == null ? "" : subDir).matches()) {
            throw new FileStorageException("非法存储子目录: " + subDir);
        }
        String relativePath = subDir + "/" + LocalDate.now().format(MONTH_FORMAT) + "/"
                + UUID.randomUUID().toString().replace("-", "") + "." + resolveExtension(originalFilename);
        Path target = resolveInsideRoot(relativePath);
        try {
            Files.createDirectories(target.getParent());
            long size = Files.copy(in, target);
            log.info("文件落盘: {} ({} bytes)", relativePath, size);
            return new StoredFile(relativePath, size);
        } catch (IOException e) {
            throw new FileStorageException("文件写入失败: " + relativePath, e);
        }
    }

    @Override
    public InputStream open(String relativePath) {
        Path path = resolveInsideRoot(relativePath);
        if (!Files.isRegularFile(path)) {
            throw new FileStorageException("文件不存在: " + relativePath);
        }
        try {
            return Files.newInputStream(path);
        } catch (IOException e) {
            throw new FileStorageException("文件读取失败: " + relativePath, e);
        }
    }

    @Override
    public void delete(String relativePath) {
        try {
            Files.deleteIfExists(resolveInsideRoot(relativePath));
        } catch (IOException | FileStorageException e) {
            // 删除失败不阻断业务（残留文件由运维清理），仅记日志
            log.warn("文件删除失败: {}, 原因: {}", relativePath, e.getMessage());
        }
    }

    /** 解析为存储根内的绝对路径；越界（路径穿越）直接拒绝 */
    private Path resolveInsideRoot(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            throw new FileStorageException("文件路径为空");
        }
        Path resolved = root.resolve(relativePath).normalize();
        if (!resolved.startsWith(root)) {
            throw new FileStorageException("非法文件路径: " + relativePath);
        }
        return resolved;
    }

    /** 取扩展名：只保留字母数字，长度 ≤ 10，取不到则用 bin */
    private String resolveExtension(String originalFilename) {
        if (originalFilename == null) {
            return "bin";
        }
        int dot = originalFilename.lastIndexOf('.');
        if (dot < 0 || dot == originalFilename.length() - 1) {
            return "bin";
        }
        String ext = originalFilename.substring(dot + 1).toLowerCase();
        return EXT_PATTERN.matcher(ext).matches() ? ext : "bin";
    }
}
