package com.hify.common.constant;

/**
 * Redis 缓存 key 规范：统一前缀与分隔符，防 key 冲突 / 误删；各 key 的 TTL 在使用处就近声明。
 *
 * <p>命名约定：{@code hify:{域}:{资源}:{id}}。跨模块共享的 key 前缀上提到本类，
 * 模块私有的 key 在模块内引用本类前缀自行拼接。</p>
 */
public final class CacheKey {

    private CacheKey() {
    }

    /** 全局前缀 */
    public static final String PREFIX = "hify";

    /** 分隔符 */
    public static final String SEPARATOR = ":";

    /** 对话历史（chat 模块，Redis 存会话消息；key：hify:chat:history:{conversationId}） */
    public static final String CHAT_HISTORY = PREFIX + SEPARATOR + "chat" + SEPARATOR + "history";

    /** 工作流实例状态（workflow 模块进度回显；key：hify:wf:status:{instanceId}） */
    public static final String WORKFLOW_STATUS = PREFIX + SEPARATOR + "wf" + SEPARATOR + "status";

    /** 限流计数（key：hify:ratelimit:{业务}:{主体}） */
    public static final String RATE_LIMIT = PREFIX + SEPARATOR + "ratelimit";

    /** 分布式锁（key：hify:lock:{业务}:{主体}） */
    public static final String LOCK = PREFIX + SEPARATOR + "lock";

    /** 对话历史 key */
    public static String chatHistory(Long conversationId) {
        return CHAT_HISTORY + SEPARATOR + conversationId;
    }

    /** 工作流实例状态 key */
    public static String workflowStatus(Long instanceId) {
        return WORKFLOW_STATUS + SEPARATOR + instanceId;
    }
}
