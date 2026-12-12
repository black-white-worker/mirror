package com.biaojing.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 沙箱试跑记录：草稿在这里隔离，发布前不写正式 check_result，
 * 历史报告因此不会被覆盖，回滚也不需要改写过去的结果。
 */
@Data
@TableName("rule_sandbox_run")
public class RuleSandboxRun {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String draftJson;
    private String ruleCode;
    private String standardVersion;
    private String diffJson;
    private String status;
    private LocalDateTime createdAt;
}
