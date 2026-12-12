package com.biaojing.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 换版整改清单项。diff 实时算一遍就丢太浪费，
 * 落库之后才能勾"已改"、按字段汇总、导出给包材供应商。
 */
@Data
@TableName("migration_item")
public class MigrationItem {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long labelId;
    private String fromVersion;
    private String toVersion;
    private String oldRuleCode;
    private String newRuleCode;
    /** ADDED / MODIFIED / REPEALED */
    private String changeType;
    private String affectedField;
    private String requiredAction;
    private String clauseOld;
    private String clauseNew;
    /** 0 未完成 / 1 已完成 */
    private Integer doneFlag;
    private LocalDateTime createdAt;
}
