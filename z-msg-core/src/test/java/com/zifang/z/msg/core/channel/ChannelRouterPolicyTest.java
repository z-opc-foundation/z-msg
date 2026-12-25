package com.zifang.z.msg.core.channel;

import com.zifang.z.msg.api.ChannelSender;
import com.zifang.z.msg.api.Channels;
import com.zifang.z.msg.api.FanOutResult;
import com.zifang.z.msg.api.Message;
import com.zifang.z.msg.api.MessageSendResult;
import com.zifang.z.msg.core.config.MessageProperties;
import com.zifang.z.msg.core.domain.entity.MsgChannelPolicyDO;
import com.zifang.z.msg.core.domain.mapper.MsgDeliveryLogMapper;
import com.zifang.z.msg.core.domain.service.MsgChannelPolicyService;
import com.zifang.z.msg.core.domain.service.MsgUserPreferenceService;
import com.zifang.z.msg.core.ratelimit.ChannelRateLimiter;
import com.zifang.z.msg.core.sender.SenderRegistry;
import com.zifang.z.msg.core.template.MessageTemplateEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 渠道策略面接入路由器（011 ⑨）：DB 降级链覆盖 yml、链空白落回 yml、
 * fanOutByPolicy 按 priority 序 fan-out 且停用通道不参与。
 */
class ChannelRouterPolicyTest {

    private static final class CountingSender implements ChannelSender {
        private final String channel;
        private final String provider;
        private final boolean succeed;
        int calls;

        CountingSender(String channel, String provider, boolean succeed) {
            this.channel = channel;
            this.provider = provider;
            this.succeed = succeed;
        }

        @Override
        public String channel() {
            return channel;
        }

        @Override
        public String provider() {
            return provider;
        }

        @Override
        public MessageSendResult send(Message message) {
            calls++;
            return succeed
                    ? MessageSendResult.ok(provider, "OK-" + calls)
                    : MessageSendResult.fail(provider, "PROVIDER_DOWN", "模拟厂商故障");
        }

        @Override
        public boolean ready() {
            return true;
        }
    }

    private MessageProperties props;
    private MsgChannelPolicyService policyService;

    @BeforeEach
    void setUp() {
        props = new MessageProperties();
        props.getRetry().setMaxAttempts(0);
        props.getRateLimit().setEnabled(false);
        policyService = Mockito.mock(MsgChannelPolicyService.class);
    }

    private void channelCfg(String channelName, String provider, String... fallbacks) {
        MessageProperties.Channel ch = new MessageProperties.Channel();
        ch.setProvider(provider);
        ch.setFallbackChannels(new ArrayList<String>(Arrays.asList(fallbacks)));
        props.getChannel().put(channelName, ch);
    }

    private static MsgChannelPolicyDO policy(String channel, int priority, int enabled, String chain) {
        MsgChannelPolicyDO r = new MsgChannelPolicyDO();
        r.setBizType("ORDER_PAID");
        r.setChannel(channel);
        r.setPriority(priority);
        r.setEnabled(enabled);
        r.setFallbackChannels(chain);
        return r;
    }

    private ChannelRouter newRouter(ChannelSender... senders) {
        SenderRegistry registry = new SenderRegistry(props,
                new ArrayList<ChannelSender>(Arrays.asList(senders)), new ArrayList<>(), new ArrayList<>());
        ChannelRouter router = new ChannelRouter();
        ReflectionTestUtils.setField(router, "senderRegistry", registry);
        ReflectionTestUtils.setField(router, "properties", props);
        ReflectionTestUtils.setField(router, "rateLimiter", new ChannelRateLimiter(1000));
        ReflectionTestUtils.setField(router, "templateEngine", Mockito.mock(MessageTemplateEngine.class));
        MsgUserPreferenceService preferenceService = Mockito.mock(MsgUserPreferenceService.class);
        // null = 无偏好限制；Mockito 缺省的空集合会被路由器当成"全屏蔽"，消息根本发不出去
        when(preferenceService.getAllowedChannels(Mockito.any(), Mockito.any())).thenReturn(null);
        when(preferenceService.isInQuietHours(Mockito.any(), Mockito.any())).thenReturn(false);
        ReflectionTestUtils.setField(router, "preferenceService", preferenceService);
        ReflectionTestUtils.setField(router, "deliveryLogMapper", Mockito.mock(MsgDeliveryLogMapper.class));
        ReflectionTestUtils.setField(router, "policyService", policyService);
        return router;
    }

    private static Message msg(String channel, String receiver) {
        Map<String, String> params = new HashMap<>();
        params.put("email", "a@b.com");
        Message m = Message.builder()
                .bizType("ORDER_PAID")
                .userId(7L)
                .channel(channel)
                .receiver(receiver)
                .subject("s")
                .content("c")
                .params(params)
                .build();
        return m;
    }

    @Test
    void policyChainOverridesYmlOnFallback() {
        channelCfg("SMS", "mock", "WEBHOOK");
        when(policyService.fallbackChain("ORDER_PAID", "SMS"))
                .thenReturn(Arrays.asList("EMAIL"));
        CountingSender sms = new CountingSender("SMS", "mock", false);
        CountingSender webhook = new CountingSender("WEBHOOK", "mock", true);
        CountingSender email = new CountingSender("EMAIL", "mock", true);
        ChannelRouter router = newRouter(sms, webhook, email);

        router.route(msg("SMS", "13800000000"));
        assertEquals(1, email.calls);
        assertEquals(0, webhook.calls, "DB 策略链存在时 yml 链不应被使用");
    }

    @Test
    void blankPolicyChainFallsBackToYml() {
        channelCfg("SMS", "mock", "EMAIL");
        when(policyService.fallbackChain("ORDER_PAID", "SMS")).thenReturn(null);
        CountingSender sms = new CountingSender("SMS", "mock", false);
        CountingSender email = new CountingSender("EMAIL", "mock", true);
        ChannelRouter router = newRouter(sms, email);

        router.route(msg("SMS", "13800000000"));
        assertEquals(1, email.calls, "策略链空白应落回 yml 降级链");
    }

    @Test
    void fanOutByPolicyOrdersByPriority() {
        // channelsOf 的契约就是"只回 enabled=1 且按 priority 升序"（服务侧测试已钉），路由器照单全收
        when(policyService.channelsOf("ORDER_PAID")).thenReturn(Arrays.asList(
                policy("EMAIL", 100, 1, null),
                policy("SMS", 200, 1, null)));
        CountingSender sms = new CountingSender("SMS", "mock", true);
        CountingSender email = new CountingSender("EMAIL", "mock", true);
        ChannelRouter router = newRouter(sms, email);

        FanOutResult result = router.fanOutByPolicy(msg(null, null),
                channel -> "EMAIL".equals(channel) ? "a@b.com" : "13800000000");
        assertEquals(2, result.getOutcomes().size());
        assertEquals("EMAIL", result.getOutcomes().get(0).getChannel(), "priority 小者先");
        assertEquals("SMS", result.getOutcomes().get(1).getChannel());
        assertEquals(1, sms.calls);
        assertEquals(1, email.calls);
    }

    @Test
    void fanOutByPolicyReturnsNullWhenNoPolicyRows() {
        when(policyService.channelsOf("BIZ_NO_POLICY")).thenReturn(new ArrayList<>());
        ChannelRouter router = newRouter();
        assertNull(router.fanOutByPolicy(msg("IN_APP", "7"), c -> null));
    }

    @Test
    void fanOutByPolicyReturnsNullWithoutPolicyService() {
        ChannelRouter router = newRouter();
        ReflectionTestUtils.setField(router, "policyService", null);
        assertNull(router.fanOutByPolicy(msg("IN_APP", "7"), c -> null));
    }

    @Test
    void fanOutByPolicyDefaultsInAppReceiverToUserId() {
        when(policyService.channelsOf("ORDER_PAID")).thenReturn(new ArrayList<>(Arrays.asList(
                policy(Channels.IN_APP, 100, 1, null))));
        ChannelRouter router = newRouter();

        FanOutResult result = router.fanOutByPolicy(msg(null, null), channel -> null);
        assertEquals(1, result.getOutcomes().size());
        assertEquals("7", result.getOutcomes().get(0).getReceiver());
    }
}
