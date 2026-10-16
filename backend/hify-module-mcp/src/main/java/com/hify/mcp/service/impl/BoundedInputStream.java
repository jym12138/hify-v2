package com.hify.mcp.service.impl;

import com.hify.mcp.enums.McpErrorCode;
import com.hify.mcp.exception.McpException;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 边读边计数的输入流，超过上限立刻抛错。
 *
 * <p><b>为什么必须边读边卡</b>：先读完再判断大小是没有意义的——一个恶意/失控的 MCP 服务器可以
 * 持续输出，等 {@code readAllBytes()} 返回时堆已经被撑爆了。上限必须在读的过程中生效。</p>
 *
 * <p>超出判定发生在 read 返回<b>之后</b>，所以最多会多读一个调用方缓冲区（通常 8KB）的量，
 * 这是可接受的：目标是防住「无界」，不是精确到字节。</p>
 */
final class BoundedInputStream extends FilterInputStream {

    private final long limit;
    private final String label;
    private long count;

    BoundedInputStream(InputStream in, long limit, String label) {
        super(in);
        this.limit = limit;
        this.label = label;
    }

    @Override
    public int read() throws IOException {
        int value = super.read();
        if (value >= 0) {
            count++;
            checkLimit();
        }
        return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        int read = super.read(buffer, offset, length);
        if (read > 0) {
            count += read;
            checkLimit();
        }
        return read;
    }

    private void checkLimit() {
        if (count > limit) {
            throw new McpException(McpErrorCode.MCP_RESPONSE_TOO_LARGE,
                    "MCP 响应体超过上限 " + limit + " 字节（" + label + "）");
        }
    }

    /** 全量读取，超限抛 {@code MCP_RESPONSE_TOO_LARGE}；调用方负责关闭流 */
    static byte[] readAll(InputStream in, int limit, String label) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(Math.min(limit, 8192));
        byte[] chunk = new byte[8192];
        BoundedInputStream bounded = new BoundedInputStream(in, limit, label);
        int read;
        while ((read = bounded.read(chunk)) >= 0) {
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    /**
     * 读一小段用于拼错误信息，<b>永不抛异常</b>。
     *
     * <p>错误路径上最不该做的事就是「为了写错误信息而再抛一个异常」，所以这里把上限当成「读到这里就停」
     * 而不是「超了要报错」，并吞掉所有 IO 异常。</p>
     */
    static String readSnippet(InputStream in, int limit) {
        try (InputStream source = in) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream(Math.min(limit, 1024));
            byte[] chunk = new byte[Math.min(limit, 1024)];
            int total = 0;
            int read;
            while (total < limit && (read = source.read(chunk, 0, Math.min(chunk.length, limit - total))) > 0) {
                buffer.write(chunk, 0, read);
                total += read;
            }
            return buffer.toString(StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }
}
