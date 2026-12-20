package com.zifang.z.msg.autoconfigure.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.zifang.z.msg.client.ZMsgClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link ZMsgClientAutoConfiguration} 装配回归：
 * <ul>
 *   <li>配了非空白 {@code z.msg.client.api-key} ⇒ 出一个 AK 身份的 {@link ZMsgClient} bean，
 *       经真实 HTTP 打 {@code /api/msg/open/send} 且带 {@code X-Api-Key}（首尾空格已裁剪）；</li>
 *   <li>api-key 缺省 / 空串 / 纯空白 ⇒ 不出 bean 且上下文不启动失败
 *       （占位符 {@code ${Z_MSG_CLIENT_APIKEY:}} 解析成空串的形态）；</li>
 *   <li>{@code base-url} 留空时自指 {@code http://127.0.0.1:${server.port:8888}}；</li>
 *   <li>宿主自定义 ZMsgClient bean 时自动退让；</li>
 *   <li>relaxed binding：环境变量名 {@code Z_MSG_CLIENT_APIKEY} 能绑上。</li>
 * </ul>
 */
class ZMsgClientAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ZMsgClientAutoConfiguration.class));

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    @Test
    void createsAkClientWhenApiKeyPresent() {
        runner.withPropertyValues(
                        "z.msg.client.base-url=http://msg:8888",
                        "z.msg.client.api-key=ak-secret-1")
                .run(ctx -> assertThat(ctx).hasSingleBean(ZMsgClient.class));
    }

    @Test
    void doesNotCreateClientWhenApiKeyAbsent() {
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).doesNotHaveBean(ZMsgClient.class);
        });
    }

    @Test
    void doesNotCreateClientWhenApiKeyBlank() {
        runner.withPropertyValues("z.msg.client.api-key=")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).doesNotHaveBean(ZMsgClient.class);
                });
        runner.withPropertyValues("z.msg.client.api-key=   ")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).doesNotHaveBean(ZMsgClient.class);
                });
    }

    @Test
    void baseUrlDefaultsToSelfProcessPort() {
        runner.withPropertyValues("z.msg.client.api-key=ak-secret-1")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(ZMsgClient.class);
                    // 默认端口 8888
                    assertThat(ZMsgClientAutoConfiguration.resolveBaseUrl(null, ctx.getEnvironment()))
                            .isEqualTo("http://127.0.0.1:8888");
                });
        runner.withPropertyValues(
                        "z.msg.client.api-key=ak-secret-1",
                        "server.port=8899")
                .run(ctx -> assertThat(ZMsgClientAutoConfiguration.resolveBaseUrl("  ", ctx.getEnvironment()))
                        .isEqualTo("http://127.0.0.1:8899"));
        runner.withPropertyValues("z.msg.client.api-key=ak-secret-1")
                .run(ctx -> assertThat(ZMsgClientAutoConfiguration.resolveBaseUrl(
                        " http://msg:8888/ ", ctx.getEnvironment()))
                        .isEqualTo("http://msg:8888/"));
    }

    @Test
    void backsOffWhenHostDefinesItsOwnClient() {
        ZMsgClient custom = new ZMsgClient() {
            @Override
            public Map<String, Object> send(com.zifang.z.msg.client.model.ZMsgSendRequest request, String token) {
                return null;
            }

            @Override
            public Map<String, Object> sendRaw(Map<String, Object> body, String token) {
                return null;
            }

            @Override
            public Map<String, Object> batchSubmit(Map<String, Object> body, String token) {
                return null;
            }

            @Override
            public Map<String, Object> publish(String eventType, Long userId, Map<String, Object> params,
                                               String token) {
                return null;
            }

            @Override
            public java.util.List<Map<String, Object>> channels(String token) {
                return null;
            }

            @Override
            public Map<String, Object> clientInfo() {
                return null;
            }
        };
        runner.withPropertyValues("z.msg.client.api-key=ak-secret-1")
                .withBean("customZMsgClient", ZMsgClient.class, () -> custom)
                .run(ctx -> assertThat(ctx.getBean(ZMsgClient.class)).isSameAs(custom));
    }

    @Test
    void relaxedBindingAcceptsUnderscoreEnvName() {
        runner.withInitializer(ctx -> {
                    ctx.getEnvironment().getPropertySources().addFirst(
                            new org.springframework.core.env.SystemEnvironmentPropertySource(
                                    "systemEnvironment",
                                    java.util.Collections.<String, Object>singletonMap(
                                            "Z_MSG_CLIENT_APIKEY", "ak-from-env")));
                    // SpringApplication 正式启动时会做这份 attach；裸 ApplicationContextRunner 不会
                    org.springframework.boot.context.properties.source.ConfigurationPropertySources
                            .attach(ctx.getEnvironment());
                })
                .run(ctx -> assertThat(ctx).hasSingleBean(ZMsgClient.class));
    }

    @Test
    void wiredClientReallyPostsOpenSendWithApiKeyHeader() throws Exception {
        final AtomicReference<String> path = new AtomicReference<String>();
        final AtomicReference<String> apiKey = new AtomicReference<String>();
        final AtomicReference<String> body = new AtomicReference<String>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                path.set(exchange.getRequestURI().getPath());
                apiKey.set(exchange.getRequestHeaders().getFirst("X-Api-Key"));
                ByteArrayOutputStreamHolder h = new ByteArrayOutputStreamHolder();
                byte[] buf = new byte[1024];
                int n;
                while ((n = exchange.getRequestBody().read(buf)) > 0) {
                    h.write(buf, 0, n);
                }
                body.set(new String(h.bytes(), StandardCharsets.UTF_8));
                byte[] resp = "{\"success\":true,\"code\":200,\"data\":{\"msgId\":\"m-1\"}}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, resp.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(resp);
                }
            }
        });
        server.start();
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        final Map<String, Object> result = new ConcurrentHashMap<String, Object>();
        runner.withPropertyValues(
                        "z.msg.client.base-url=" + baseUrl,
                        "z.msg.client.api-key=  ak-spaced-777  ")
                .run(ctx -> result.put("resp",
                        ctx.getBean(ZMsgClient.class).sendRaw(
                                java.util.Collections.<String, Object>singletonMap("channel", "EMAIL"), null)));

        assertThat(path.get()).isEqualTo("/api/msg/open/send");
        assertThat(apiKey.get()).isEqualTo("ak-spaced-777");
        assertThat(body.get()).contains("\"channel\"").contains("EMAIL");
        assertThat(result.get("resp")).isNotNull();
    }

    private static final class ByteArrayOutputStreamHolder {
        private final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();

        void write(byte[] b, int off, int len) {
            out.write(b, off, len);
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }
}
