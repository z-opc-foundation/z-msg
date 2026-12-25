package com.zifang.z.msg.web.api;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.zifang.util.core.meta.Result;
import com.zifang.z.meta.api.annotation.BizApi;
import com.zifang.z.meta.api.annotation.BizField;
import com.zifang.z.meta.api.annotation.BizParam;
import com.zifang.z.msg.core.config.MessageProperties;
import com.zifang.z.msg.core.domain.entity.MsgChannelPolicyDO;
import com.zifang.z.msg.core.domain.service.MsgChannelPolicyService;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 渠道策略管理 API（011 ⑨ 渠道策略面）
 * <p>
 * POST /api/msg/channelPolicy/list              分页列表（可按 bizType 过滤）
 * POST /api/msg/channelPolicy                   创建
 * PUT  /api/msg/channelPolicy/{id}              更新
 * DELETE /api/msg/channelPolicy/{id}            删除
 * POST /api/msg/channelPolicy/cache/refresh     手动重建策略缓存
 * GET  /api/msg/channelPolicy/strategy/{bizType} 生效策略视图（DB 行 + yml 缺省降级链来源标注）
 */
@RestController
@RequestMapping("/api/msg/channelPolicy")
public class MsgChannelPolicyController {

    @Resource
    private MsgChannelPolicyService policyService;

    @Resource
    private MessageProperties properties;

    @PostMapping("/list")
    @BizApi(summary = "list", description = "", tags = { "z-msg" })
    public Result<IPage<MsgChannelPolicyDO>> list(@RequestBody @BizParam(name = "body", type = BizField.FieldType.JSON, description = "", position = BizParam.Position.BODY) Map<String, Object> body) {
        int page = body.containsKey("page") ? ((Number) body.get("page")).intValue() : 1;
        int size = body.containsKey("size") ? ((Number) body.get("size")).intValue() : 20;
        String bizType = (String) body.getOrDefault("bizType", "");
        return Result.success(policyService.page(page, size, bizType));
    }

    @PostMapping
    @BizApi(summary = "create", description = "", tags = { "z-msg" })
    public Result<MsgChannelPolicyDO> create(@RequestBody @BizParam(name = "t", type = BizField.FieldType.STRING, description = "", position = BizParam.Position.BODY) MsgChannelPolicyDO t) {
        return Result.success(policyService.create(t));
    }

    @PutMapping("/{id}")
    @BizApi(summary = "update", description = "", tags = { "z-msg" })
    public Result<MsgChannelPolicyDO> update(@PathVariable @BizParam(name = "id", type = BizField.FieldType.INTEGER, description = "", position = BizParam.Position.PATH) Long id,
                                             @RequestBody @BizParam(name = "t", type = BizField.FieldType.STRING, description = "", position = BizParam.Position.BODY) MsgChannelPolicyDO t) {
        String operator = "system";
        return Result.success(policyService.update(id, t, operator));
    }

    @DeleteMapping("/{id}")
    @BizApi(summary = "delete", description = "", tags = { "z-msg" })
    public Result<Boolean> delete(@PathVariable @BizParam(name = "id", type = BizField.FieldType.INTEGER, description = "", position = BizParam.Position.PATH) Long id) {
        return Result.success(policyService.delete(id));
    }

    @PostMapping("/cache/refresh")
    @BizApi(summary = "refreshCache", description = "", tags = { "z-msg" })
    public Result<String> refreshCache() {
        policyService.refreshCache();
        return Result.success("渠道策略缓存已刷新");
    }

    /**
     * 生效策略视图：DB 策略行（priority 升序）+ 每条通道的降级链及其来源
     * （policy = DB 覆盖，yml = 缺省链）。没配策略的 bizType 返回空 rows。
     */
    @GetMapping("/strategy/{bizType}")
    @BizApi(summary = "strategy", description = "", tags = { "z-msg" })
    public Result<Map<String, Object>> strategy(@PathVariable @BizParam(name = "bizType", type = BizField.FieldType.STRING, description = "", position = BizParam.Position.PATH) String bizType) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("bizType", bizType);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (MsgChannelPolicyDO row : policyService.allOf(bizType)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.getId());
            item.put("channel", row.getChannel());
            item.put("priority", row.getPriority());
            item.put("enabled", row.getEnabled());
            List<String> chain = policyService.fallbackChain(bizType, row.getChannel());
            if (chain != null) {
                item.put("fallback", chain);
                item.put("fallbackSource", "policy");
            } else {
                item.put("fallback",
                        properties.channelCfg(row.getChannel()).getFallbackChannels());
                item.put("fallbackSource", "yml");
            }
            rows.add(item);
        }
        view.put("rows", rows);
        return Result.success(view);
    }
}
