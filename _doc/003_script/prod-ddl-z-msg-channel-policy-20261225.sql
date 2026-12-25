-- 生产 RDS oc 手工执行（011 ⑨ 渠道策略面：z_msg_channel_policy）。
-- 规矩：DDL 只手工跑，不进任何自动执行链；z-msg-core 的 schema-mysql.sql 已含同款建表
-- 语句（幂等 CREATE TABLE IF NOT EXISTS），本文件是给存量生产库的交付副本，可安全重跑。
-- 执行前先查表是否已存在，执行后回读 SHOW CREATE TABLE 对账。

CREATE TABLE IF NOT EXISTS `z_msg_channel_policy` (
    `id`                BIGINT       NOT NULL AUTO_INCREMENT,
    `biz_type`          VARCHAR(64)  NOT NULL COMMENT '业务类型 = Message.bizType',
    `channel`           VARCHAR(32)  NOT NULL COMMENT '介质，取值见 Channels 常量',
    `priority`          INT          NOT NULL DEFAULT 100 COMMENT 'fan-out 顺序，小者先',
    `enabled`           TINYINT      NOT NULL DEFAULT 1 COMMENT '1=参与 fan-out 0=不参与',
    `fallback_channels` VARCHAR(255)          DEFAULT NULL COMMENT '主通道失败后的降级链，逗号分隔；空 = 用 yml 缺省',
    `tenant_code`       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '空串而非 NULL：MySQL 唯一索引不约束 NULL',
    `domain_code`       VARCHAR(64)           DEFAULT NULL,
    `created_time`      DATETIME     NOT NULL,
    `updated_time`      DATETIME     NOT NULL,
    `created_by`        VARCHAR(64)           DEFAULT NULL,
    `updated_by`        VARCHAR(64)           DEFAULT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_policy_biz_channel` (`biz_type`, `channel`, `tenant_code`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '渠道策略面：按业务类型管理 fan-out 通道与降级链（DB 策略优先于 yml 缺省）';

-- 执行后回读校验：
-- SHOW CREATE TABLE `z_msg_channel_policy`;
-- SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'z_msg_channel_policy';
