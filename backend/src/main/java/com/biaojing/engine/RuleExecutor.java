package com.biaojing.engine;

import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.enums.CheckStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 规则执行器：规则 JSON → AST → 求值 → 四状态。
 * 只负责“怎么执行一条规则”，不负责“这条规则是什么”，
 * 规则内容归规则库，这样现场加规则才不用改代码。
 */
@Component
@RequiredArgsConstructor
public class RuleExecutor {

    private final ObjectMapper objectMapper;
    private final ConditionEvaluator evaluator;

    public Executed execute(RuleEntity rule, EvalContext ctx) {
        ConditionNode root;
        try {
            root = objectMapper.readValue(rule.getConditionJson(), ConditionNode.class);
        } catch (Exception e) {
            return new Executed(CheckStatus.NEED_VERIFY, null, rule.getExpectedDesc(), null,
                    "规则条件解析失败，需人工检查: " + e.getMessage());
        }

        EvalNode trace = evaluator.evaluate(root, ctx);
        CheckStatus status = mapStatus(trace);
        String actual = firstValue(trace, true);
        String expected = firstValue(trace, false);
        if (expected == null) {
            expected = rule.getExpectedDesc();
        }
        return new Executed(status, actual, expected, trace, trace.getMessage());
    }

    private CheckStatus mapStatus(EvalNode root) {
        String state = root.getState();
        if ("TRUE".equals(state)) {
            return CheckStatus.PASSED;
        }
        if ("FALSE".equals(state)) {
            return CheckStatus.MISMATCH;
        }
        return "MISSING".equals(root.getReason()) ? CheckStatus.INSUFFICIENT : CheckStatus.NEED_VERIFY;
    }

    private String firstValue(EvalNode node, boolean actual) {
        if (node == null) {
            return null;
        }
        String value = actual ? node.getActual() : node.getExpected();
        if (value != null && !value.isBlank()) {
            return value;
        }
        if (node.getChildren() != null) {
            for (EvalNode child : node.getChildren()) {
                String v = firstValue(child, actual);
                if (v != null) {
                    return v;
                }
            }
        }
        return null;
    }

    /** 执行结果：状态 + 实际值 + 期望值 + 轨迹 */
    public record Executed(CheckStatus status, String actual, String expected,
                           EvalNode trace, String message) {
    }
}
