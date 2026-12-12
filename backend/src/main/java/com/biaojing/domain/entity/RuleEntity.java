package com.biaojing.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("rule")
public class RuleEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String ruleCode;
    private String ruleName;
    private String standardCode;
    private String standardVersion;
    private String clauseNo;
    private String categoryScope;
    private String checkType;
    private String measurementBasis;
    private String severity;
    private String actionLevel;
    /** 条件树 AST 的 JSON 原文 */
    private String conditionJson;
    private String expectedDesc;
    private String humanText;
    private String evidenceRef;
    private Integer enabled;
    private Integer version;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
