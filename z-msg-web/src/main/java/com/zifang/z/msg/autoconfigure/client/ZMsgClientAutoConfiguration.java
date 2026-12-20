package com.zifang.z.msg.autoconfigure.client;

import com.zifang.z.msg.client.ZMsgClient;
import com.zifang.z.msg.client.ZMsgClientFactory;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * {@code ZMsgClient} 自动装配：配了 {@code z.msg.client.api-key}（且值非空）就给出一个
 * AK 身份的 {@link ZMsgClient} bean，宿主（以及 z-mcp 的 client 自动暴露）直接
 * {@code @Resource ZMsgClient} 注入即可，不用每个宿主自己 new。
 *
 * <p>为什么不配 {@code base-url} 也能装配：all-in-one 形态里 z-msg 与宿主同进程，
 * {@code base-url} 留空即自指 {@code http://127.0.0.1:${server.port:8888}} —— 与
 * z-script 的 {@code ZMsgScriptMessageSender} 同一口径，避免宿主换端口就失效。
 *
 * <p>条件用 {@link OnNonBlankMsgClientApiKeyCondition} 而非 {@code @ConditionalOnProperty}：
 * 后者只判属性存在，占位符 {@code ${Z_MSG_CLIENT_APIKEY:}} 解析成空串时仍会放行，
 * 建出没有凭据的客户端。没配 AK 时一个 bean 都不出，调用方按缺省分支走。
 *
 * <p>凭据只进 {@link ZMsgClientFactory#remote(String, String)}，日志里只打 baseUrl。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(ZMsgClient.class)
@Conditional(OnNonBlankMsgClientApiKeyCondition.class)
@EnableConfigurationProperties(ZMsgClientProperties.class)
public class ZMsgClientAutoConfiguration {

    private static final Logger log = LogManager.getLogger(ZMsgClientAutoConfiguration.class);

    static final String DEFAULT_PORT = "8888";

    @Bean
    @ConditionalOnMissingBean(ZMsgClient.class)
    public ZMsgClient zMsgClient(ZMsgClientProperties properties, Environment env) {
        String url = resolveBaseUrl(properties.getBaseUrl(), env);
        ZMsgClient client = ZMsgClientFactory.remote(url, properties.getApiKey().trim());
        log.info("[z-msg-client] ZMsgClient 装配完成（AK 身份），baseUrl={}", url);
        return client;
    }

    static String resolveBaseUrl(String rawBaseUrl, Environment env) {
        if (rawBaseUrl != null && !rawBaseUrl.trim().isEmpty()) {
            return rawBaseUrl.trim();
        }
        String port = env == null ? null : env.getProperty("server.port");
        if (port == null || port.trim().isEmpty()) {
            port = DEFAULT_PORT;
        }
        return "http://127.0.0.1:" + port.trim();
    }
}
