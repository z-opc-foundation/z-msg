package com.zifang.z.msg.core.domain.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zifang.z.meta.api.annotation.BizMethod;
import com.zifang.z.msg.core.domain.entity.MsgChannelPolicyDO;
import com.zifang.z.msg.core.domain.mapper.MsgChannelPolicyMapper;
import jakarta.annotation.Resource;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import com.zifang.util.core.lang.StringUtil;

/**
 * 渠道策略服务（011 ⑨）：按业务类型管理 fan-out 通道集合与降级链。
 *
 * <p>读路径全走缓存（策略行是小表，但投递热路径不能每次 SELECT）；任何写操作
 * 与显式 {@link #refreshCache()} 落库后整表重建缓存，与模板引擎的缓存刷新同款口径。</p>
 */
@Service
public class MsgChannelPolicyService {

    private static final Logger log = LogManager.getLogger(MsgChannelPolicyService.class);

    private static final int DEFAULT_PRIORITY = 100;

    @Resource
    private MsgChannelPolicyMapper policyMapper;

    /** bizType → 该 bizType 的全部策略行（含停用）；写后整表重建。 */
    private final AtomicReference<Map<String, List<MsgChannelPolicyDO>>> cache =
            new AtomicReference<>(Collections.emptyMap());

    @BizMethod(name = "page", module = "z-msg", description = "", operation = BizMethod.Operation.QUERY)
    public IPage<MsgChannelPolicyDO> page(int pageNum, int pageSize, String bizType) {
        LambdaQueryWrapper<MsgChannelPolicyDO> qw = new LambdaQueryWrapper<>();
        if (bizType != null && !bizType.isEmpty()) {
            qw.eq(MsgChannelPolicyDO::getBizType, bizType);
        }
        qw.orderByAsc(MsgChannelPolicyDO::getPriority)
                .orderByAsc(MsgChannelPolicyDO::getChannel);
        return policyMapper.selectPage(new Page<>(pageNum, pageSize), qw);
    }

    @BizMethod(name = "getById", module = "z-msg", description = "", operation = BizMethod.Operation.QUERY)
    public MsgChannelPolicyDO getById(Long id) {
        return policyMapper.selectById(id);
    }

    @Transactional
    @BizMethod(name = "create", module = "z-msg", description = "", operation = BizMethod.Operation.CREATE)
    public MsgChannelPolicyDO create(MsgChannelPolicyDO t) {
        if (t.getPriority() == null) {
            t.setPriority(DEFAULT_PRIORITY);
        }
        if (t.getEnabled() == null) {
            t.setEnabled(1);
        }
        if (t.getTenantCode() == null) {
            t.setTenantCode("");
        }
        t.setCreatedTime(LocalDateTime.now());
        t.setUpdatedTime(LocalDateTime.now());
        policyMapper.insert(t);
        refreshCache();
        return t;
    }

    @Transactional
    @BizMethod(name = "update", module = "z-msg", description = "", operation = BizMethod.Operation.UPDATE)
    public MsgChannelPolicyDO update(Long id, MsgChannelPolicyDO t, String operator) {
        MsgChannelPolicyDO old = policyMapper.selectById(id);
        if (old == null) {
            throw new RuntimeException("渠道策略不存在: id=" + id);
        }
        old.setChannel(t.getChannel() != null ? t.getChannel() : old.getChannel());
        old.setPriority(t.getPriority() != null ? t.getPriority() : old.getPriority());
        old.setEnabled(t.getEnabled() != null ? t.getEnabled() : old.getEnabled());
        old.setFallbackChannels(t.getFallbackChannels());
        old.setDomainCode(t.getDomainCode() != null ? t.getDomainCode() : old.getDomainCode());
        old.setUpdatedTime(LocalDateTime.now());
        old.setUpdatedBy(operator);
        policyMapper.updateById(old);
        refreshCache();
        log.info("[MsgChannelPolicy] updated id={} channel={} operator={}", id, old.getChannel(), operator);
        return old;
    }

    @Transactional
    @BizMethod(name = "delete", module = "z-msg", description = "", operation = BizMethod.Operation.DELETE)
    public boolean delete(Long id) {
        policyMapper.deleteById(id);
        refreshCache();
        return true;
    }

    /** 整表重建缓存；投递热路径只读缓存，不碰库。缓存里的 list 建好后不再变更，整表换引用。 */
    public void refreshCache() {
        List<MsgChannelPolicyDO> all = policyMapper.selectList(new LambdaQueryWrapper<>());
        Map<String, List<MsgChannelPolicyDO>> byBiz = new ConcurrentHashMap<>();
        for (MsgChannelPolicyDO row : all) {
            if (row.getBizType() == null) {
                continue;
            }
            byBiz.computeIfAbsent(row.getBizType(), k -> new ArrayList<>()).add(row);
        }
        cache.set(byBiz);
    }

    /**
     * 某业务类型参与 fan-out 的通道集合（enabled=1，priority 升序；无策略返回空表）。
     */
    public List<MsgChannelPolicyDO> channelsOf(String bizType) {
        List<MsgChannelPolicyDO> rows = allOf(bizType);
        List<MsgChannelPolicyDO> enabled = new ArrayList<>();
        for (MsgChannelPolicyDO row : rows) {
            if (Integer.valueOf(1).equals(row.getEnabled())) {
                enabled.add(row);
            }
        }
        enabled.sort(Comparator.comparing(MsgChannelPolicyDO::getPriority,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return enabled;
    }

    /**
     * 某业务类型某通道的降级链；无策略行或链为空返回 null（调用方落到 yml 缺省）。
     */
    public List<String> fallbackChain(String bizType, String channel) {
        for (MsgChannelPolicyDO row : allOf(bizType)) {
            if (!row.getChannel().equalsIgnoreCase(channel)) {
                continue;
            }
            String chain = row.getFallbackChannels();
            if (chain == null || chain.trim().isEmpty()) {
                return null;
            }
            List<String> list = new ArrayList<>();
            for (String part : chain.split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    list.add(trimmed);
                }
            }
            return list.isEmpty() ? null : list;
        }
        return null;
    }

    /** 某业务类型的全部策略行（含停用），无策略返回空表。 */
    public List<MsgChannelPolicyDO> allOf(String bizType) {
        if (StringUtil.isBlank(bizType)) {
            return Collections.emptyList();
        }
        Map<String, List<MsgChannelPolicyDO>> snapshot = cache.get();
        List<MsgChannelPolicyDO> rows = snapshot.get(bizType);
        if (rows != null) {
            return new ArrayList<>(rows);
        }
        // 未见过这个 bizType：按 bizType 惰性加载一次并记入缓存（空表也是"已知无策略"），
        // 避免没配策略的业务类型每次 fan-out 都打一次库。手工改库走 /cache/refresh。
        List<MsgChannelPolicyDO> loaded = policyMapper.selectList(
                new LambdaQueryWrapper<MsgChannelPolicyDO>()
                        .eq(MsgChannelPolicyDO::getBizType, bizType));
        Map<String, List<MsgChannelPolicyDO>> updated = new ConcurrentHashMap<>(snapshot);
        updated.put(bizType, new ArrayList<>(loaded));
        cache.compareAndSet(snapshot, updated);
        return new ArrayList<>(loaded);
    }
}
