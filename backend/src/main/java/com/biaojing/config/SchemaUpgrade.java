package com.biaojing.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 轻量结构升级：MySQL 不支持 ADD COLUMN IF NOT EXISTS，
 * 这里按 information_schema 判断后再 ALTER，保证老库能平滑升到识别管线版本。
 * 只加列，不删不改类型，避免启动时做破坏性操作。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SchemaUpgrade implements ApplicationRunner {

    private final JdbcTemplate jdbc;

    @Override
    public void run(ApplicationArguments args) {
        addColumnIfMissing("label_field", "image_id", "BIGINT NULL COMMENT '所属图片层'");
        addColumnIfMissing("label_field", "raw_text", "VARCHAR(1024) NULL COMMENT '命中的原始文本片段'");
        addColumnIfMissing("label_field", "source", "VARCHAR(16) NOT NULL DEFAULT 'AUTO' COMMENT 'AUTO/MANUAL'");
        addColumnIfMissing("label_field", "engine", "VARCHAR(64) NULL COMMENT 'cloud/local/preset/manual'");
        addColumnIfMissing("label_field", "bbox_json", "VARCHAR(512) NULL COMMENT '原图坐标系四点框 JSON'");
        addColumnIfMissing("label_image", "total_ms", "BIGINT NULL COMMENT '端到端总耗时'");
    }

    private void addColumnIfMissing(String table, String column, String ddl) {
        List<Integer> exists = jdbc.queryForList(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND table_name = ? AND column_name = ?",
                Integer.class, table, column);
        if (exists.isEmpty() || exists.get(0) == 0) {
            jdbc.execute("ALTER TABLE `" + table + "` ADD COLUMN `" + column + "` " + ddl);
            log.info("结构升级: {}.{} 已添加", table, column);
        }
    }
}
