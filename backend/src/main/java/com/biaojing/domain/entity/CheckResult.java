package com.biaojing.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 一条规则一条结论。trace_json 存 AST 逐节点执行轨迹，
 * 答辩时展开的就是这一列，不允许用静态截图代替。
 */
@Data
@TableName("check_result")
public class CheckResult {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long labelId;
    private String skuCode;
    private String ruleCode;
    private Integer ruleVersion;
    private String standardVersion;
    private String status;
    private String severity;
    private String actualValue;
    private String expectedValue;
    private String clauseNo;
    private String humanText;
    private String evidenceFieldKey;
    private String traceJson;
    private String batchId;
    private LocalDateTime createdAt;
}
