package com.biaojing.service;

import com.biaojing.domain.entity.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 启动迁移：schema.sql 只能建新表，加列要单独做。
 *
 * <p>顺序很关键：先补 owner_id 列 → 建默认管理员 → 种子数据导入 → 回填 owner_id。
 * 所以本 Runner 排在 SeedService 之后（@Order(1)），否则种子标签会漏掉归属。</p>
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class DataBootstrap implements ApplicationRunner {

    private final JdbcTemplate jdbc;
    private final AuthService authService;

    @Override
    public void run(ApplicationArguments args) {
        ensureOwnerColumn();
        AppUser admin = authService.ensureDefaultUser();
        int fixed = jdbc.update("UPDATE `label` SET `owner_id` = ? WHERE `owner_id` IS NULL", admin.getId());
        if (fixed > 0) {
            log.info("已把 {} 条历史标签归属到默认管理员 {}", fixed, admin.getUsername());
        }
    }

    /** MySQL 8 不支持 ADD COLUMN IF NOT EXISTS，只能查 information_schema 后决定是否执行 */
    private void ensureOwnerColumn() {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE()
                   AND table_name = 'label'
                   AND column_name = 'owner_id'
                """, Integer.class);
        if (count != null && count > 0) {
            return;
        }
        jdbc.execute("ALTER TABLE `label` ADD COLUMN `owner_id` BIGINT NULL COMMENT '归属账号' AFTER `id`");
        log.info("已为 label 表补充 owner_id 列");
    }
}
