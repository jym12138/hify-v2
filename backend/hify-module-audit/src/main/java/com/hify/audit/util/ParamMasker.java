package com.hify.audit.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Set;

/**
 * 审计参数/结果脱敏：按字段名黑名单递归替换为 {@code ***}。
 *
 * <p>覆盖密码类（password / oldPassword / newPassword）、密钥类（apiKey / secret）、
 * 令牌类（token / authorization）。黑名单按小写匹配，命中整个字段值替换，
 * 不试图「保留前几位」——审计只需要知道「传了」，不需要知道「传了什么」。</p>
 *
 * <p>对请求参数与返回结果两棵 JSON 树都应用：登录接口的返回里带 token，也必须脱敏。</p>
 */
public final class ParamMasker {

    /** 脱敏占位符 */
    public static final String MASK = "***";

    /** 字段名黑名单（统一小写比较） */
    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password", "oldpassword", "newpassword",
            "apikey", "api_key",
            "secret",
            "token", "accesstoken", "refreshtoken",
            "authorization");

    private ParamMasker() {
    }

    /**
     * 递归脱敏：ObjectNode 逐字段检查黑名单后递归；ArrayNode 逐元素递归；
     * 值节点原样返回。
     */
    public static JsonNode mask(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            obj.properties().forEach(entry -> {
                if (SENSITIVE_KEYS.contains(entry.getKey().toLowerCase())) {
                    entry.setValue(JsonNodeFactory.instance.textNode(MASK));
                } else {
                    entry.setValue(mask(entry.getValue()));
                }
            });
            return obj;
        }
        if (node instanceof ArrayNode arr) {
            for (int i = 0; i < arr.size(); i++) {
                arr.set(i, mask(arr.get(i)));
            }
            return arr;
        }
        return node;
    }
}
