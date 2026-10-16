package com.hify.knowledge.service.impl;

/**
 * pgvector 文本形式编解码（模块内私有工具）。
 *
 * <p>工程无 pgvector-java 依赖、也没有 vector 类型的 TypeHandler，向量一律以
 * {@code '[0.1,0.2,...]'} 文本参数传入原生 SQL，由 PG 侧 {@code ?::vector} 转换。</p>
 */
final class PgVectorCodec {

    private PgVectorCodec() {
    }

    /** float[] → '[0.1,0.2,...]'（无空格，减少传输体积） */
    static String toLiteral(float[] vector) {
        StringBuilder sb = new StringBuilder(vector.length * 12 + 2).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(vector[i]);
        }
        return sb.append(']').toString();
    }
}
