package com.zifang.z.msg.core.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.zifang.z.meta.api.annotation.BizField;
import com.zifang.z.meta.api.annotation.BizModel;

import java.time.LocalDateTime;

/**
 * 渠道策略面（011 ⑨）：按业务类型管理 fan-out 通道集合与降级链，
 * 优先级 DB 策略 &gt; yml {@code z-msg.channel.<X>.fallback-channels} 缺省。
 */
@BizModel(name = "渠道策略（z_msg_channel_policy）", module = "z-msg",
        description = "按业务类型管理 fan-out 通道与降级链；DB 策略优先于 yml 缺省。")
@TableName("z_msg_channel_policy")
public class MsgChannelPolicyDO {

    @TableId(type = IdType.AUTO)
    @BizField(name = "id", type = BizField.FieldType.INTEGER)
    private Long id;

    /**
     * 业务类型 = Message.bizType
     */
    @BizField(name = "业务类型 = Message.bizType", type = BizField.FieldType.STRING)
    private String bizType;

    /**
     * 渠道（SMS / EMAIL / IN_APP / WEBHOOK / IM_* / PUSH_*，取值见 Channels 常量）
     */
    @BizField(name = "介质，取值见 Channels 常量", type = BizField.FieldType.STRING)
    private String channel;

    /**
     * fan-out 顺序，小者先
     */
    @BizField(name = "fan-out 顺序，小者先", type = BizField.FieldType.INTEGER)
    private Integer priority;

    /**
     * 1=参与 fan-out 0=不参与
     */
    @BizField(name = "1=参与 fan-out 0=不参与", type = BizField.FieldType.INTEGER)
    private Integer enabled;

    /**
     * 主通道失败后的降级链（逗号分隔；空 = 用 yml 缺省）
     */
    @BizField(name = "主通道失败后的降级链（逗号分隔；空 = 用 yml 缺省）", type = BizField.FieldType.STRING)
    private String fallbackChannels;

    @BizField(name = "空串而非 NULL：MySQL 唯一索引不约束 NULL，用 NULL 会让同一 (biz_type,channel) 重复建策略", type = BizField.FieldType.STRING)
    private String tenantCode;
    @BizField(name = "domainCode", type = BizField.FieldType.STRING)
    private String domainCode;
    @BizField(name = "createdTime", type = BizField.FieldType.DATETIME)
    private LocalDateTime createdTime;
    @BizField(name = "updatedTime", type = BizField.FieldType.DATETIME)
    private LocalDateTime updatedTime;
    @BizField(name = "createdBy", type = BizField.FieldType.STRING)
    private String createdBy;
    @BizField(name = "updatedBy", type = BizField.FieldType.STRING)
    private String updatedBy;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getBizType() {
        return bizType;
    }

    public void setBizType(String bizType) {
        this.bizType = bizType;
    }

    public String getChannel() {
        return channel;
    }

    public void setChannel(String channel) {
        this.channel = channel;
    }

    public Integer getPriority() {
        return priority;
    }

    public void setPriority(Integer priority) {
        this.priority = priority;
    }

    public Integer getEnabled() {
        return enabled;
    }

    public void setEnabled(Integer enabled) {
        this.enabled = enabled;
    }

    public String getFallbackChannels() {
        return fallbackChannels;
    }

    public void setFallbackChannels(String fallbackChannels) {
        this.fallbackChannels = fallbackChannels;
    }

    public String getTenantCode() {
        return tenantCode;
    }

    public void setTenantCode(String tenantCode) {
        this.tenantCode = tenantCode;
    }

    public String getDomainCode() {
        return domainCode;
    }

    public void setDomainCode(String domainCode) {
        this.domainCode = domainCode;
    }

    public LocalDateTime getCreatedTime() {
        return createdTime;
    }

    public void setCreatedTime(LocalDateTime createdTime) {
        this.createdTime = createdTime;
    }

    public LocalDateTime getUpdatedTime() {
        return updatedTime;
    }

    public void setUpdatedTime(LocalDateTime updatedTime) {
        this.updatedTime = updatedTime;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }
}
