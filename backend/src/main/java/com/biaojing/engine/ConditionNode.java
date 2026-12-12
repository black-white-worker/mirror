package com.biaojing.engine;

import lombok.Data;

import java.util.List;

/**
 * 条件树节点。这是规则 JSON 与求值器之间的唯一契约，改动会波及
 * 前端规则编辑、AST 遍历、版本 diff、沙箱影响差异，因此优先冻结。
 *
 * type:
 *   GROUP     逻辑组，op 取 AND / OR / NOT，children 为子节点
 *   CONDITION 单字段判定，op 取 EXISTS / EQ / GE / LE / BETWEEN / REGEX / CONTAINS ...
 *   STRATEGY  固定策略计算，strategy 取 NRV / ENERGY 等
 */
@Data
public class ConditionNode {

    private String type;
    private String op;
    private String field;
    private String value;
    private String value2;
    private String unit;
    private String strategy;
    private String note;
    private List<ConditionNode> children;
}
