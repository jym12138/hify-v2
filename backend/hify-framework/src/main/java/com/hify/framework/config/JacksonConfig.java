package com.hify.framework.config;

import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.format.DateTimeFormatter;

/**
 * JSON 时间序列化统一格式（见 db-standards 1.2：时间统一 {@code yyyy-MM-dd HH:mm:ss}）。
 *
 * <p>LocalDateTime 默认 ISO 格式（带 T），本配置统一为业务约定格式，作用于全局 ObjectMapper（含 HTTP 请求/响应）。</p>
 *
 * <p>Long 统一序列化为字符串：雪花 ID 是 19 位 bigint，超出 JS Number.MAX_SAFE_INTEGER（2^53-1，16 位），
 * 以 JSON 数字返回时前端解析会丢精度（如 2095330603831226369 → 2095330603831226300），导致按 id 查询/更新/删除报“不存在”。
 * 反序列化方向 Jackson 默认支持字符串 → Long 强转，前端回传字符串 id 无需额外处理。</p>
 *
 * <p><b>这些约定只作用于「对前端的响应」，不能带进「对第三方服务的请求体」</b>：给第三方发的 JSON 必须按对方
 * 的协议原样表达，数字就是数字。典型的坑是 MCP 客户端——它若复用本实例序列化 JSON-RPC 报文，
 * 数字参数会被写成字符串（{@code "days": 2} → {@code "days": "2"}），对方按 JSON Schema 严格校验直接报类型错。
 * 所以 MCP 模块自带一个干净的 ObjectMapper（{@code com.hify.mcp.service.impl.McpJson#PROTOCOL_MAPPER}）。
 * 新增任何对外调用时，请同样自备 mapper，不要注入这一个。</p>
 */
@Configuration
public class JacksonConfig {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer jacksonCustomizer() {
        return builder -> {
            builder.serializers(new LocalDateTimeSerializer(DATE_TIME));
            builder.deserializers(new LocalDateTimeDeserializer(DATE_TIME));
            builder.serializers(new LocalDateSerializer(DATE));
            builder.deserializers(new LocalDateDeserializer(DATE));
            // Long/long → String，防止雪花 ID 在前端 JS 丢精度
            builder.serializerByType(Long.class, ToStringSerializer.instance);
            builder.serializerByType(Long.TYPE, ToStringSerializer.instance);
        };
    }
}
