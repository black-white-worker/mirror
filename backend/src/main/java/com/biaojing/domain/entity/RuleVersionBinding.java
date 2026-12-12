package com.biaojing.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;

/**
 * 规则与标准版本的绑定关系。同一条规则可以只在 2025 版启用，
 * 换版 diff 就是对齐两份绑定结果集得到的。
 */
@Data
@TableName("rule_version_binding")
public class RuleVersionBinding {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long ruleId;
    private String standardVersion;
    private LocalDate effectiveFrom;
    private String status;
}
