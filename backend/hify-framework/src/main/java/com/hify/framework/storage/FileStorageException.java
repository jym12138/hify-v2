package com.hify.framework.storage;

/**
 * 文件存储异常（framework 不依赖业务错误码，由调用方包装为模块异常）。
 */
public class FileStorageException extends RuntimeException {

    public FileStorageException(String message) {
        super(message);
    }

    public FileStorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
