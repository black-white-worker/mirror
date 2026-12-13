-- =====================================================================
-- 标镜 数据库结构 v0.1（幂等版，可被应用启动时自动执行）
-- 目标库：MySQL 8.x（生产实测 8.4.13，兼容 8.0）
-- 说明：
--   1. 本文件不含 DROP、不含 CREATE DATABASE，重复执行不会丢数据；
--   2. 由 spring.sql.init 在启动时执行（DB_INIT=always，可关闭）；
--   3. 需要推倒重建时用同目录 reset.sql，那是破坏性脚本，别在生产随手跑。
--   4. 全部使用 utf8mb4，时间统一 datetime（不用 timestamp，避开时区换算）
-- =====================================================================

SET NAMES utf8mb4;

-- ---------------------------------------------------------------- 标准与条款
CREATE TABLE IF NOT EXISTS `clause` (
    `id`               BIGINT       NOT NULL AUTO_INCREMENT,
    `standard_code`    VARCHAR(32)  NOT NULL COMMENT 'GB 7718-2025',
    `standard_version` VARCHAR(16)  NOT NULL COMMENT '2011 / 2025',
    `clause_no`        VARCHAR(32)  NOT NULL COMMENT '条款号 4.3.2',
    `clause_text`      TEXT         NOT NULL COMMENT '条款正文（与规则表分开存，不混解释）',
    `scope`            VARCHAR(128)          DEFAULT NULL,
    `source_url`       VARCHAR(512)          DEFAULT NULL,
    `created_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_clause` (`standard_code`, `standard_version`, `clause_no`)
) ENGINE = InnoDB COMMENT ='条款库';

-- ---------------------------------------------------------------- 规则
CREATE TABLE IF NOT EXISTS `rule` (
    `id`                 BIGINT       NOT NULL AUTO_INCREMENT,
    `rule_code`          VARCHAR(64)  NOT NULL COMMENT '规则编号，跨版本稳定，diff 以此对齐',
    `rule_name`          VARCHAR(128) NOT NULL,
    `standard_code`      VARCHAR(32)           DEFAULT NULL,
    `standard_version`   VARCHAR(16)           DEFAULT NULL,
    `clause_no`          VARCHAR(32)           DEFAULT NULL,
    `category_scope`     VARCHAR(64)           DEFAULT NULL COMMENT '适用品类，逗号分隔',
    `check_type`         VARCHAR(16)  NOT NULL DEFAULT 'COMBINE' COMMENT 'NUMERIC/FORMAT/TEXT/COMBINE',
    `measurement_basis`  VARCHAR(16)  NOT NULL DEFAULT 'NONE' COMMENT 'PER_100G/PER_100ML/PER_SERVING/NONE',
    `severity`           VARCHAR(16)  NOT NULL DEFAULT 'ERROR' COMMENT 'ERROR/WARN/INFO',
    `action_level`       VARCHAR(16)  NOT NULL DEFAULT 'MUST_FIX' COMMENT 'MUST_FIX/SHOULD_FIX/SUGGEST',
    `condition_json`     MEDIUMTEXT   NOT NULL COMMENT '条件树 AST（见 docs/契约说明）',
    `expected_desc`      VARCHAR(256)          DEFAULT NULL,
    `human_text`         VARCHAR(512)          DEFAULT NULL COMMENT '一句人话解释',
    `evidence_ref`       VARCHAR(128)          DEFAULT NULL COMMENT '证据引用：真实标签编号或正反案例编号',
    `enabled`            TINYINT      NOT NULL DEFAULT 1,
    `version`            INT          NOT NULL DEFAULT 1,
    `created_at`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_rule_code_version` (`rule_code`, `version`),
    KEY `idx_rule_enabled` (`enabled`)
) ENGINE = InnoDB COMMENT ='判定规则';

-- ---------------------------------------------------------------- 规则与标准版本绑定
CREATE TABLE IF NOT EXISTS `rule_version_binding` (
    `id`               BIGINT      NOT NULL AUTO_INCREMENT,
    `rule_id`          BIGINT      NOT NULL,
    `standard_version` VARCHAR(16) NOT NULL,
    `effective_from`   DATE                 DEFAULT NULL,
    `status`           VARCHAR(16) NOT NULL DEFAULT 'ENABLED' COMMENT 'ENABLED/DISABLED/DRAFT',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_binding` (`rule_id`, `standard_version`),
    KEY `idx_binding_version` (`standard_version`, `status`)
) ENGINE = InnoDB COMMENT ='同一规则在不同标准版本下的启用状态';

-- ---------------------------------------------------------------- 标签
CREATE TABLE IF NOT EXISTS `label` (
    `id`            BIGINT       NOT NULL AUTO_INCREMENT,
    `label_no`      VARCHAR(64)  NOT NULL,
    `product_name`  VARCHAR(128)          DEFAULT NULL,
    `category`      VARCHAR(32)           DEFAULT NULL COMMENT '糕点/饮料',
    `sku_code`      VARCHAR(64)           DEFAULT NULL,
    `net_content`   VARCHAR(32)           DEFAULT NULL,
    `image_key`     VARCHAR(256)          DEFAULT NULL COMMENT '存储 key，local 为相对路径，minio 为对象名',
    `raw_text`      MEDIUMTEXT            DEFAULT NULL COMMENT '录入或 OCR 的原文',
    `source`        VARCHAR(16)  NOT NULL DEFAULT 'TEXT' COMMENT 'TEXT/IMAGE/MANUAL',
    `status`        VARCHAR(16)  NOT NULL DEFAULT 'DRAFT',
    `production_date` DATE                DEFAULT NULL,
    `shelf_life_days` INT                 DEFAULT NULL,
    `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_label_no` (`label_no`),
    KEY `idx_label_sku` (`sku_code`)
) ENGINE = InnoDB COMMENT ='标签实例';

-- ---------------------------------------------------------------- 标签字段（结构化 + 坐标 + 置信度）
CREATE TABLE IF NOT EXISTS `label_field` (
    `id`              BIGINT        NOT NULL AUTO_INCREMENT,
    `label_id`        BIGINT        NOT NULL,
    `field_key`       VARCHAR(64)   NOT NULL COMMENT 'net_content/ingredient_text/energy/protein/...',
    `field_label`     VARCHAR(64)            DEFAULT NULL,
    `field_value`     VARCHAR(512)           DEFAULT NULL,
    `unit`            VARCHAR(16)            DEFAULT NULL,
    `numeric_value`   DECIMAL(18, 4)         DEFAULT NULL,
    `confidence`      DECIMAL(5, 4)  NOT NULL DEFAULT 1.0000,
    `bbox_x`          INT                    DEFAULT NULL,
    `bbox_y`          INT                    DEFAULT NULL,
    `bbox_w`          INT                    DEFAULT NULL,
    `bbox_h`          INT                    DEFAULT NULL,
    `image_page`      INT           NOT NULL DEFAULT 0,
    `manual_corrected` TINYINT      NOT NULL DEFAULT 0,
    `image_id`        BIGINT                DEFAULT NULL COMMENT '所属图片层',
    `raw_text`        VARCHAR(1024)         DEFAULT NULL COMMENT '命中的原始文本片段',
    `source`          VARCHAR(16)   NOT NULL DEFAULT 'AUTO' COMMENT 'AUTO/MANUAL',
    `engine`          VARCHAR(64)           DEFAULT NULL COMMENT 'cloud/local/preset/manual',
    `bbox_json`       VARCHAR(512)          DEFAULT NULL COMMENT '原图坐标系四点框 JSON',
    `created_at`      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_field_label` (`label_id`, `field_key`)
) ENGINE = InnoDB COMMENT ='标签结构化字段';

-- ---------------------------------------------------------------- 核对结果
CREATE TABLE IF NOT EXISTS `check_result` (
    `id`               BIGINT       NOT NULL AUTO_INCREMENT,
    `label_id`         BIGINT                DEFAULT NULL,
    `sku_code`         VARCHAR(64)           DEFAULT NULL,
    `rule_code`        VARCHAR(64)  NOT NULL,
    `rule_version`     INT          NOT NULL DEFAULT 1,
    `standard_version` VARCHAR(16)  NOT NULL,
    `status`           VARCHAR(16)  NOT NULL COMMENT 'PASSED/MISMATCH/NEED_VERIFY/INSUFFICIENT',
    `severity`         VARCHAR(16)           DEFAULT NULL,
    `actual_value`     VARCHAR(512)          DEFAULT NULL,
    `expected_value`   VARCHAR(512)          DEFAULT NULL,
    `clause_no`        VARCHAR(32)           DEFAULT NULL,
    `human_text`       VARCHAR(512)          DEFAULT NULL,
    `evidence_field_key` VARCHAR(64)         DEFAULT NULL,
    `trace_json`       MEDIUMTEXT            DEFAULT NULL COMMENT 'AST 执行轨迹，答辩逐节点展开用',
    `batch_id`         VARCHAR(64)           DEFAULT NULL,
    `created_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_result_label_ver` (`label_id`, `standard_version`),
    KEY `idx_result_batch` (`batch_id`),
    KEY `idx_result_rule` (`rule_code`, `standard_version`)
) ENGINE = InnoDB COMMENT ='核对结论（一条规则一条结论）';

-- ---------------------------------------------------------------- 换版影响项
CREATE TABLE IF NOT EXISTS `migration_item` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT,
    `label_id`        BIGINT                DEFAULT NULL COMMENT '针对哪个标签算出来的清单',
    `from_version`    VARCHAR(16)           DEFAULT NULL,
    `to_version`      VARCHAR(16)           DEFAULT NULL,
    `old_rule_code`   VARCHAR(64)           DEFAULT NULL,
    `new_rule_code`   VARCHAR(64)           DEFAULT NULL,
    `change_type`     VARCHAR(16)  NOT NULL COMMENT 'ADDED/MODIFIED/REPEALED/SPLIT/MERGED',
    `affected_field`  VARCHAR(64)           DEFAULT NULL,
    `required_action` VARCHAR(256)          DEFAULT NULL,
    `clause_old`      VARCHAR(32)           DEFAULT NULL,
    `clause_new`      VARCHAR(32)           DEFAULT NULL,
    `done_flag`       TINYINT      NOT NULL DEFAULT 0 COMMENT '0 未完成 / 1 已完成',
    `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_migration_field` (`affected_field`),
    KEY `idx_migration_label` (`label_id`, `from_version`, `to_version`)
) ENGINE = InnoDB COMMENT ='换版整改清单（可勾选完成、可导出给包材供应商）';

-- ---------------------------------------------------------------- 规则沙箱试跑记录
CREATE TABLE IF NOT EXISTS `rule_sandbox_run` (
    `id`               BIGINT      NOT NULL AUTO_INCREMENT,
    `draft_json`       MEDIUMTEXT  NOT NULL COMMENT '草稿规则（含条件树）',
    `rule_code`        VARCHAR(64)          DEFAULT NULL,
    `standard_version` VARCHAR(16) NOT NULL,
    `diff_json`        MEDIUMTEXT           DEFAULT NULL COMMENT '受影响单品与结论差异',
    `status`           VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/DISCARDED',
    `created_at`       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_sandbox_code` (`rule_code`, `status`)
) ENGINE = InnoDB COMMENT ='沙箱草稿隔离：发布前不污染正式结果';

-- ---------------------------------------------------------------- 单品与包材台账
CREATE TABLE IF NOT EXISTS `sku_ledger` (
    `id`                BIGINT       NOT NULL AUTO_INCREMENT,
    `sku_code`          VARCHAR(64)  NOT NULL,
    `product_name`      VARCHAR(128)          DEFAULT NULL,
    `packaging_version` VARCHAR(32)           DEFAULT NULL,
    `stock_qty`         INT          NOT NULL DEFAULT 0 COMMENT '旧包材库存量',
    `production_date`   DATE                  DEFAULT NULL,
    `shelf_life_days`   INT                   DEFAULT NULL,
    `channel`           VARCHAR(64)           DEFAULT NULL,
    `priority`          INT          NOT NULL DEFAULT 100 COMMENT '越小越先改',
    `plan_action`       VARCHAR(256)          DEFAULT NULL,
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sku_pkg` (`sku_code`, `packaging_version`)
) ENGINE = InnoDB COMMENT ='换版台账';

-- ---------------------------------------------------------------- 图片层（识别管线）
CREATE TABLE IF NOT EXISTS `label_image` (
    `id`                BIGINT       NOT NULL AUTO_INCREMENT,
    `label_id`          BIGINT                DEFAULT NULL,
    `original_key`      VARCHAR(256) NOT NULL COMMENT '原图 key，证据源头',
    `rectified_key`     VARCHAR(256)          DEFAULT NULL COMMENT '矫正图 key',
    `processed_key`     VARCHAR(256)          DEFAULT NULL COMMENT '实际送 OCR 的压缩图 key',
    `original_width`    INT                   DEFAULT NULL,
    `original_height`   INT                   DEFAULT NULL,
    `processed_width`   INT                   DEFAULT NULL,
    `processed_height`  INT                   DEFAULT NULL,
    `scale`             DECIMAL(12,6)         DEFAULT NULL COMMENT '原图到处理图的缩放比例',
    `matrix_json`       VARCHAR(512)          DEFAULT NULL COMMENT '3×3 透视矩阵，行主序',
    `crop_x`            DECIMAL(10,2)         DEFAULT NULL,
    `crop_y`            DECIMAL(10,2)         DEFAULT NULL,
    `compress_ratio`    DECIMAL(12,6)         DEFAULT NULL COMMENT '压缩系数 k',
    `rectified`         TINYINT      NOT NULL DEFAULT 0 COMMENT '1 已矫正 / 0 未矫正',
    `degrade_reason`    VARCHAR(256)          DEFAULT NULL,
    `quality_json`      TEXT                  DEFAULT NULL,
    `quality_advice`    VARCHAR(256)          DEFAULT NULL,
    `capture_note`      VARCHAR(256)          DEFAULT NULL,
    `stage_ms_json`     VARCHAR(512)          DEFAULT NULL COMMENT '各阶段耗时',
    `total_ms`          BIGINT                DEFAULT NULL COMMENT '端到端总耗时',
    `data_source`       VARCHAR(16)           DEFAULT NULL COMMENT 'CLOUD/LOCAL/PRESET/NONE',
    `ocr_request_id`    VARCHAR(128)          DEFAULT NULL,
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_image_label` (`label_id`)
) ENGINE = InnoDB COMMENT ='标签图片处理档案';

-- ---------------------------------------------------------------- 原始层（每次识别调用）
CREATE TABLE IF NOT EXISTS `ocr_call` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `label_id`    BIGINT                DEFAULT NULL,
    `image_id`    BIGINT                DEFAULT NULL,
    `provider`    VARCHAR(64)  NOT NULL,
    `request_id`  VARCHAR(128)          DEFAULT NULL,
    `http_status` INT                   DEFAULT NULL,
    `elapsed_ms`  BIGINT                DEFAULT NULL,
    `success`     TINYINT      NOT NULL DEFAULT 0,
    `error`       VARCHAR(512)          DEFAULT NULL,
    `raw_json`    MEDIUMTEXT            DEFAULT NULL COMMENT '厂商完整响应，不裁剪',
    `image_hash`  CHAR(64)              DEFAULT NULL,
    `called_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_ocr_image` (`image_id`),
    KEY `idx_ocr_hash` (`image_hash`, `success`)
) ENGINE = InnoDB COMMENT ='OCR 调用原始记录';

-- ---------------------------------------------------------------- 账号（单机演示：账号用于隔离数据，不追求多用户并发）
CREATE TABLE IF NOT EXISTS `app_user` (
    `id`            BIGINT       NOT NULL AUTO_INCREMENT,
    `username`      VARCHAR(64)  NOT NULL,
    `password_hash` VARCHAR(100) NOT NULL COMMENT 'BCrypt 散列，不存明文',
    `display_name`  VARCHAR(64)           DEFAULT NULL,
    `role`          VARCHAR(16)  NOT NULL DEFAULT 'OWNER' COMMENT 'OWNER/VIEWER',
    `enabled`       TINYINT      NOT NULL DEFAULT 1,
    `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `last_login_at` DATETIME              DEFAULT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_name` (`username`)
) ENGINE = InnoDB COMMENT ='工作台账号';

-- ---------------------------------------------------------------- 核对会话（一次核对动作的快照）
CREATE TABLE IF NOT EXISTS `check_session` (
    `id`                 BIGINT      NOT NULL AUTO_INCREMENT,
    `owner_id`           BIGINT      NOT NULL COMMENT '归属账号',
    `standard_version`   VARCHAR(16) NOT NULL,
    `trigger_type`       VARCHAR(16) NOT NULL DEFAULT 'BATCH' COMMENT 'BATCH/SINGLE',
    `title`              VARCHAR(128)         DEFAULT NULL,
    `label_count`        INT         NOT NULL DEFAULT 0,
    `issue_count`        INT         NOT NULL DEFAULT 0,
    `passed`             INT         NOT NULL DEFAULT 0,
    `mismatch`           INT         NOT NULL DEFAULT 0,
    `need_verify`        INT         NOT NULL DEFAULT 0,
    `insufficient`       INT         NOT NULL DEFAULT 0,
    `internal_issues`    INT         NOT NULL DEFAULT 0,
    `packaging_pending`  INT         NOT NULL DEFAULT 0,
    `payload_json`       LONGTEXT             DEFAULT NULL COMMENT '会话行级快照，报告重算不覆盖历史会话',
    `created_at`         DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_session_owner` (`owner_id`, `created_at`)
) ENGINE = InnoDB COMMENT ='核对会话（历史快照，按账号隔离）';
