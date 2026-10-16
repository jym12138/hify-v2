-- =============================================================================
-- V7: kb_segment.embedding 维度 1536 -> 2048，并重建向量索引
--
-- 原因：知识库实际使用的向量化模型是火山方舟 doubao-embedding-vision，返回 2048 维
-- （该网关不支持 dimensions 参数，压不到 1536）。维度必须与模型输出一致，否则写入会
-- 被应用侧的维度校验（错误码 4015）拦下。
--
-- 关键约束：pgvector 的 hnsw / ivfflat 索引**最多支持 2000 维**（vector 类型），
-- 直接对 vector(2048) 建 HNSW 会报 "column cannot have more than 2000 dimensions for hnsw index"。
-- 官方解法是用 halfvec（半精度，支持到 4000 维）建索引，因此这里：
--   - 列类型保持 vector(2048)：全精度存储，与模型输出一致；
--   - 索引建在表达式 (embedding::halfvec(2048)) 上，检索 SQL 用同一表达式即可命中索引。
-- halfvec 只用于索引与距离计算，cosine 排序精度损失在 1e-3 量级，对阈值判定无影响。
--
-- 幂等 + 不阻塞启动：任一步失败只告警并降级（无向量索引 = 精确顺序扫描），不让 Flyway 报错
-- 导致应用起不来。kb_segment 是派生数据，迁移时为空表，无重嵌入成本。
-- =============================================================================

DO $$
DECLARE
    current_type text;
BEGIN
    SELECT format_type(atttypid, atttypmod) INTO current_type
    FROM pg_attribute
    WHERE attrelid = 'kb_segment'::regclass
      AND attname = 'embedding'
      AND attnum > 0;

    IF current_type = 'vector(2048)' THEN
        RAISE NOTICE 'kb_segment.embedding 已是 vector(2048)，跳过维度变更';
    ELSE
        DROP INDEX IF EXISTS idx_kb_segment_embedding;
        ALTER TABLE kb_segment ALTER COLUMN embedding TYPE vector(2048);
        RAISE NOTICE 'kb_segment.embedding 维度 % -> vector(2048)', current_type;
    END IF;

    -- 向量索引：halfvec 表达式索引（vector(2048) 无法直接建 HNSW）
    IF to_regclass('idx_kb_segment_embedding') IS NULL THEN
        BEGIN
            CREATE INDEX idx_kb_segment_embedding
                ON kb_segment USING hnsw ((embedding::halfvec(2048)) halfvec_cosine_ops)
                WHERE deleted = 0;
            RAISE NOTICE '已创建 halfvec 表达式 HNSW 索引 idx_kb_segment_embedding';
        EXCEPTION WHEN OTHERS THEN
            RAISE WARNING '向量索引创建失败（%），本次不建索引，检索退化为精确顺序扫描；数据量上来后需手工补索引', SQLERRM;
        END;
    END IF;
END $$;

COMMENT ON COLUMN kb_segment.embedding IS '向量（维度随 embedding 模型，当前 2048 = doubao-embedding-vision；索引为 (embedding::halfvec(2048)) 表达式 HNSW，因 vector 类型 HNSW 上限 2000 维）';
