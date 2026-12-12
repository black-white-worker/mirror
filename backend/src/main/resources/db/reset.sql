-- =====================================================================
-- 标镜 数据库重置脚本（破坏性，会清空 biaojing 库全部数据）
-- 只用于：本地重建、演示前重置。生产环境严禁随手执行。
--
-- 用法：
--   mysql -uroot -p < reset.sql
--   mysql -uroot -p biaojing < schema.sql
--
-- 说明：应用启动时只会执行幂等的 schema.sql，不会执行本文件。
-- =====================================================================

DROP DATABASE IF EXISTS `biaojing`;

CREATE DATABASE `biaojing`
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

-- 授权对象按环境填，默认给应用账号
-- CREATE USER IF NOT EXISTS 'biaojing'@'%' IDENTIFIED BY 'biaojing';
-- GRANT ALL PRIVILEGES ON `biaojing`.* TO 'biaojing'@'%';
-- FLUSH PRIVILEGES;
