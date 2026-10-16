package com.hify.common.util;

/**
 * 粗粒度 token 估算：用于 prompt 历史裁剪的预算控制，不追求精确（不引 tiktoken 类依赖）。
 *
 * <p>经验值：CJK / 全角字符 ≈ 1 token/字，其余（ASCII 等）≈ 1 token/4 字符。
 * 估算刻意偏保守（宁可高估提前截断，也不要低估被上游按超上下文拒掉）。</p>
 */
public final class TokenEstimator {

    /** 单条消息的固定开销（role 包装、分隔符等） */
    public static final int MESSAGE_OVERHEAD = 4;

    private TokenEstimator() {
    }

    /** 估算文本 token 数（不含 {@link #MESSAGE_OVERHEAD}） */
    public static int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int wide = 0;
        int narrow = 0;
        for (int i = 0; i < text.length(); i++) {
            if (isWide(text.charAt(i))) {
                wide++;
            } else {
                narrow++;
            }
        }
        // 非宽字符 4 个算 1 token，向上取整
        return wide + (narrow + 3) / 4;
    }

    /** 单条消息的整体开销：正文 + 固定开销 */
    public static int estimateMessage(String text) {
        return estimate(text) + MESSAGE_OVERHEAD;
    }

    /** 中日韩文字、全角标点、假名按 1 字 ≈ 1 token 计 */
    private static boolean isWide(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF)      // CJK 统一汉字
                || (c >= 0x3000 && c <= 0x303F)  // CJK 标点
                || (c >= 0xFF00 && c <= 0xFFEF)  // 全角字符
                || (c >= 0x3040 && c <= 0x30FF); // 日文假名
    }
}
