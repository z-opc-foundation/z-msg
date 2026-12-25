package com.zifang.z.msg.core.domain.service;

import com.zifang.z.msg.core.domain.entity.MsgChannelPolicyDO;
import com.zifang.z.msg.core.domain.mapper.MsgChannelPolicyMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 渠道策略服务（011 ⑨）：CRUD 缺省值、fan-out 通道序、降级链解析与缓存口径。
 */
class MsgChannelPolicyServiceTest {

    private MsgChannelPolicyService service;
    private MsgChannelPolicyMapper mapper;

    @BeforeEach
    void setUp() {
        service = new MsgChannelPolicyService();
        mapper = Mockito.mock(MsgChannelPolicyMapper.class);
        ReflectionTestUtils.setField(service, "policyMapper", mapper);
    }

    private static MsgChannelPolicyDO row(String channel, int priority, int enabled, String chain) {
        MsgChannelPolicyDO r = new MsgChannelPolicyDO();
        r.setBizType("ORDER_PAID");
        r.setChannel(channel);
        r.setPriority(priority);
        r.setEnabled(enabled);
        r.setFallbackChannels(chain);
        return r;
    }

    @Test
    void createFillsDefaultsAndRefreshesCache() {
        MsgChannelPolicyDO t = new MsgChannelPolicyDO();
        t.setBizType("ORDER_PAID");
        t.setChannel("SMS");
        when(mapper.selectList(any())).thenReturn(new ArrayList<>());
        MsgChannelPolicyDO saved = service.create(t);
        assertEquals(100, saved.getPriority());
        assertEquals(Integer.valueOf(1), saved.getEnabled());
        assertEquals("", saved.getTenantCode());
        // 惰性加载缓存已知道这个 bizType 没有策略行，不再打库
        assertTrue(service.allOf("ORDER_PAID").isEmpty());
    }

    @Test
    void channelsOfFiltersDisabledAndSortsByPriority() {
        when(mapper.selectList(any())).thenReturn(new ArrayList<>(Arrays.asList(
                row("SMS", 200, 1, null),
                row("EMAIL", 100, 1, null),
                row("WEBHOOK", 50, 0, null),
                row("IN_APP", 150, 1, null))));
        List<MsgChannelPolicyDO> channels = service.channelsOf("ORDER_PAID");
        assertEquals(3, channels.size());
        assertEquals("EMAIL", channels.get(0).getChannel());
        assertEquals("IN_APP", channels.get(1).getChannel());
        assertEquals("SMS", channels.get(2).getChannel());
    }

    @Test
    void fallbackChainParsesCommaListAndTrims() {
        when(mapper.selectList(any())).thenReturn(new ArrayList<>(Arrays.asList(
                row("SMS", 100, 1, " WEBHOOK , EMAIL , "))));
        assertEquals(Arrays.asList("WEBHOOK", "EMAIL"), service.fallbackChain("ORDER_PAID", "sms"));
    }

    @Test
    void fallbackChainReturnsNullWhenRowBlankOrMissing() {
        when(mapper.selectList(any())).thenReturn(new ArrayList<>(Arrays.asList(
                row("SMS", 100, 1, "  "))));
        // 行存在但链空白 → null，路由器落到 yml 缺省
        assertNull(service.fallbackChain("ORDER_PAID", "SMS"));
        // 行不存在 → null
        assertNull(service.fallbackChain("ORDER_PAID", "EMAIL"));
        // bizType 为空 → null
        assertNull(service.fallbackChain(null, "SMS"));
    }

    @Test
    void lazyLoadMarksEmptyBizTypeAndCacheSurvivesAcrossReads() {
        // 第一次读：查库一次；第二次读：不再打库（空表也记入缓存）
        when(mapper.selectList(any())).thenReturn(new ArrayList<>());
        assertTrue(service.allOf("BIZ_A").isEmpty());
        assertTrue(service.allOf("BIZ_A").isEmpty());
        Mockito.verify(mapper, Mockito.times(1)).selectList(any());
    }
}
