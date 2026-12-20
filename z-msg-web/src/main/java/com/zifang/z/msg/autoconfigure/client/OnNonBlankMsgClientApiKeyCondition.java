package com.zifang.z.msg.autoconfigure.client;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * 条件装配：{@code z.msg.client.api-key} 非空白时才成立。
 *
 * <p>不走 {@code @ConditionalOnProperty}：它只判属性是否存在、不判值是否为空，而占位符写法
 * {@code api-key=${Z_MSG_CLIENT_APIKEY:}} 在环境变量未注入时会解析成空串，条件照样成立
 * ⇒ 建出没有 AK 的客户端 ⇒ MCP/脚本侧每次调用都是 401。
 *
 * <p>用 {@code Binder} 而不是 {@code Environment.getProperty}：relaxed binding 下
 * 环境变量是 {@code Z_MSG_CLIENT_APIKEY}（去横线），直接拼属性名读不到。
 */
public class OnNonBlankMsgClientApiKeyCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        ZMsgClientProperties props = org.springframework.boot.context.properties.bind.Binder
                .get(context.getEnvironment())
                .bind("z.msg.client", ZMsgClientProperties.class)
                .orElseGet(ZMsgClientProperties::new);
        String apiKey = props.getApiKey();
        return apiKey != null && !apiKey.trim().isEmpty();
    }
}
