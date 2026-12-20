package com.zifang.z.msg.autoconfigure.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code z.msg.client.*} 配置：给 {@link ZMsgClientAutoConfiguration} 建
 * {@code ZMsgClient} bean 用。
 *
 * <p>命名与 z-opc 宿主既有口径保持一致（{@code z.msg.client.base-url} /
 * {@code z.msg.client.api-key}，环境变量 relaxed binding 为
 * {@code Z_MSG_CLIENT_BASEURL} / {@code Z_MSG_CLIENT_APIKEY}）。
 */
@ConfigurationProperties(prefix = "z.msg.client")
public class ZMsgClientProperties {

    /**
     * 消息中心 base URL。留空时（且配了 api-key）默认指向本进程
     * {@code http://127.0.0.1:${server.port:8888}}（all-in-one 内嵌 z-msg 的自指形态）。
     */
    private String baseUrl;

    /**
     * 客户端 AK（走 {@code X-Api-Key} 头）。配了它就按 AK 身份打
     * {@code /api/msg/open/send}；不配则走平台 token 身份（方法参数给 token）。
     * 凭据只进请求头，绝不进日志。
     */
    private String apiKey;

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }
}
