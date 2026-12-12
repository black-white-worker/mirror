package com.biaojing.engine;

import com.biaojing.domain.entity.LabelField;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 条件树求值器。逐个节点产出可解释的轨迹，四状态在这里产生，
 * 不做任何“预先判定”，保证每个结论都能追溯到字段值与条件真值。
 */
@Component
@RequiredArgsConstructor
public class ConditionEvaluator {

    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final UnitConverter converter;
    private final StrategyRegistry strategyRegistry;

    public EvalNode evaluate(ConditionNode node, EvalContext ctx) {
        if (node == null) {
            return EvalNode.unknown("MISSING", "空条件节点");
        }
        String type = node.getType() == null ? "CONDITION" : node.getType().toUpperCase();
        return switch (type) {
            case "GROUP" -> evalGroup(node, ctx);
            case "STRATEGY" -> evalStrategy(node, ctx);
            default -> evalCondition(node, ctx);
        };
    }

    // ---------------------------------------------------------------- 逻辑组
    private EvalNode evalGroup(ConditionNode node, EvalContext ctx) {
        String op = node.getOp() == null ? "AND" : node.getOp().toUpperCase();
        EvalNode out = new EvalNode();
        out.setOp("GROUP:" + op);
        out.setMessage(node.getNote());

        List<EvalNode> kids = new ArrayList<>();
        if (node.getChildren() != null) {
            for (ConditionNode child : node.getChildren()) {
                kids.add(evaluate(child, ctx));
            }
        }
        out.setChildren(kids);

        boolean anyTrue = kids.stream().anyMatch(k -> "TRUE".equals(k.getState()));
        boolean anyFalse = kids.stream().anyMatch(k -> "FALSE".equals(k.getState()));
        boolean anyUnknown = kids.stream().anyMatch(k -> "UNKNOWN".equals(k.getState()));

        switch (op) {
            case "OR" -> {
                if (anyTrue) {
                    out.setState("TRUE");
                } else if (anyUnknown) {
                    out.setState("UNKNOWN");
                    out.setReason(pickReason(kids));
                    out.setMessage("无任一子条件成立，且存在无法判定的子项");
                } else {
                    out.setState("FALSE");
                }
            }
            case "NOT" -> {
                EvalNode first = kids.isEmpty() ? null : kids.get(0);
                if (first == null) {
                    out.setState("UNKNOWN");
                    out.setReason("MISSING");
                    out.setMessage("NOT 缺少子条件");
                } else if ("UNKNOWN".equals(first.getState())) {
                    out.setState("UNKNOWN");
                    out.setReason(first.getReason());
                    out.setMessage("取反的输入无法判定");
                } else {
                    out.setState("TRUE".equals(first.getState()) ? "FALSE" : "TRUE");
                }
            }
            default -> {
                if (anyFalse) {
                    out.setState("FALSE");
                } else if (anyUnknown) {
                    out.setState("UNKNOWN");
                    out.setReason(pickReason(kids));
                    out.setMessage("存在无法判定的子项");
                } else {
                    out.setState("TRUE");
                }
            }
        }

        out.setActual(joinChild(kids, true));
        out.setExpected(node.getNote() != null ? node.getNote() : joinChild(kids, false));
        return out;
    }

    private String pickReason(List<EvalNode> kids) {
        List<String> reasons = kids.stream()
                .filter(k -> "UNKNOWN".equals(k.getState()))
                .map(EvalNode::getReason)
                .toList();
        if (reasons.contains("MISSING")) {
            return "MISSING";
        }
        // 缺字段比"识别不清"更需要补数据，所以 MISSING 优先；
        // 两者都没有时才归到"值无法判定"
        return reasons.contains("LOW_CONFIDENCE") ? "LOW_CONFIDENCE" : "UNPARSEABLE";
    }

    private String joinChild(List<EvalNode> kids, boolean actual) {
        List<String> parts = new ArrayList<>();
        for (EvalNode k : kids) {
            String v = actual ? k.getActual() : k.getExpected();
            if (v != null && !v.isBlank() && !parts.contains(v)) {
                parts.add(v);
            }
            if (parts.size() >= 3) {
                break;
            }
        }
        return parts.isEmpty() ? null : String.join(" | ", parts);
    }

    // ---------------------------------------------------------------- 策略
    private EvalNode evalStrategy(ConditionNode node, EvalContext ctx) {
        StrategyHandler handler = strategyRegistry.get(node.getStrategy());
        EvalNode out = new EvalNode();
        out.setOp("STRATEGY:" + node.getStrategy());
        out.setField(node.getField());
        if (node.getField() != null && ctx.has(node.getField()) && ctx.lowConfidence(node.getField())) {
            out.setState("UNKNOWN");
            out.setReason("LOW_CONFIDENCE");
            out.setActual(ctx.get(node.getField()).getFieldValue());
            out.setMessage("字段 " + node.getField() + " 置信度 "
                    + String.format("%.2f", ctx.confidence(node.getField()))
                    + " 低于阈值 " + String.format("%.2f", ctx.confidenceThreshold()) + "，需人工确认后再判");
            return out;
        }
        if (handler == null) {
            out.setState("UNKNOWN");
            out.setReason("UNPARSEABLE");
            out.setMessage("策略未实现: " + node.getStrategy());
            return out;
        }
        StrategyHandler.StrategyResult r = handler.apply(ctx, node);
        out.setState(r.state());
        out.setReason(r.reason());
        out.setActual(r.actual());
        out.setExpected(r.expected());
        out.setMessage(r.message());
        return out;
    }

    // ---------------------------------------------------------------- 单字段判定
    private EvalNode evalCondition(ConditionNode node, EvalContext ctx) {
        String op = node.getOp() == null ? "EXISTS" : node.getOp().toUpperCase();
        String key = node.getField();
        LabelField f = ctx.get(key);

        EvalNode out = new EvalNode();
        out.setOp(op);
        out.setField(key);
        out.setExpected(describeExpected(node));

        // 识别置信度不够时，先抬到"需核实"，不让一次模糊识别直接变成"不一致"
        if (f != null && f.getFieldValue() != null && !f.getFieldValue().isBlank() && ctx.lowConfidence(key)) {
            out.setState("UNKNOWN");
            out.setReason("LOW_CONFIDENCE");
            out.setActual(f.getFieldValue());
            out.setMessage("字段 " + key + " 置信度 "
                    + String.format("%.2f", ctx.confidence(key))
                    + " 低于阈值 " + String.format("%.2f", ctx.confidenceThreshold()) + "，需人工确认后再判");
            return out;
        }

        if ("EXISTS".equals(op)) {
            boolean exists = f != null && f.getFieldValue() != null && !f.getFieldValue().isBlank();
            out.setState(exists ? "TRUE" : "FALSE");
            out.setReason(exists ? "NONE" : "MISSING");
            out.setActual(exists ? f.getFieldValue() : "(缺失)");
            out.setMessage(exists ? "字段已标示" : "字段未标示");
            return out;
        }

        if ("EMPTY".equals(op)) {
            boolean empty = f == null || f.getFieldValue() == null || f.getFieldValue().isBlank();
            out.setState(empty ? "TRUE" : "FALSE");
            out.setReason("NONE");
            out.setActual(empty ? "(空)" : f.getFieldValue());
            out.setMessage(empty ? "字段为空" : "字段非空");
            return out;
        }

        if (f == null || f.getFieldValue() == null) {
            out.setState("UNKNOWN");
            out.setReason("MISSING");
            out.setActual("(缺失)");
            out.setMessage("字段缺失，无法判定 " + key);
            return out;
        }

        String actual = f.getFieldValue();
        out.setActual(actual);

        switch (op) {
            case "CONTAINS" -> {
                boolean hit = node.getValue() != null && actual.contains(node.getValue());
                out.setState(hit ? "TRUE" : "FALSE");
                out.setReason("NONE");
                out.setMessage(hit ? "命中关键字" : "未命中关键字");
            }
            case "NOT_CONTAINS" -> {
                boolean miss = node.getValue() == null || !actual.contains(node.getValue());
                out.setState(miss ? "TRUE" : "FALSE");
                out.setReason("NONE");
                out.setMessage(miss ? "未包含指定内容" : "包含指定内容");
            }
            case "REGEX" -> matchRegex(node, actual, out);
            case "EQ", "NE", "GT", "GE", "LT", "LE", "BETWEEN" -> compareNumeric(op, f, node, out);
            default -> {
                out.setState("UNKNOWN");
                out.setReason("UNPARSEABLE");
                out.setMessage("未知算子: " + op);
            }
        }
        return out;
    }

    private void matchRegex(ConditionNode node, String actual, EvalNode out) {
        if (node.getValue() == null) {
            out.setState("UNKNOWN");
            out.setReason("UNPARSEABLE");
            out.setMessage("正则表达式为空");
            return;
        }
        try {
            boolean hit = Pattern.compile(node.getValue()).matcher(actual).find();
            out.setState(hit ? "TRUE" : "FALSE");
            out.setReason("NONE");
            out.setMessage(hit ? "命中表达式" : "未命中表达式");
        } catch (PatternSyntaxException e) {
            out.setState("UNKNOWN");
            out.setReason("UNPARSEABLE");
            out.setMessage("正则表达式非法: " + e.getDescription());
        }
    }

    private void compareNumeric(String op, LabelField f, ConditionNode node, EvalNode out) {
        BigDecimal actual = f.getNumericValue();
        if (actual == null) {
            actual = tryParse(f.getFieldValue());
        }
        if (actual == null) {
            out.setState("UNKNOWN");
            out.setReason("UNPARSEABLE");
            out.setMessage("字段值无法解析为数值: " + f.getFieldValue());
            return;
        }

        BigDecimal expectedRaw = tryParse(node.getValue());
        if (expectedRaw == null) {
            out.setState("UNKNOWN");
            out.setReason("UNPARSEABLE");
            out.setMessage("规则期望值非法: " + node.getValue());
            return;
        }

        String expectedUnit = node.getUnit() != null ? node.getUnit() : f.getUnit();
        UnitConverter.Normalized na = converter.normalize(actual, f.getUnit());
        UnitConverter.Normalized nb = converter.normalize(expectedRaw, expectedUnit);
        if (na == null || nb == null) {
            out.setState("UNKNOWN");
            out.setReason("UNPARSEABLE");
            out.setMessage("单位无法归一: " + f.getUnit() + " / " + expectedUnit);
            return;
        }
        if (!na.dimension().equals(nb.dimension())) {
            out.setState("UNKNOWN");
            out.setReason("UNPARSEABLE");
            out.setMessage("量纲不一致: " + na.dimension() + " 与 " + nb.dimension());
            return;
        }

        out.setActual(na.value().stripTrailingZeros().toPlainString());
        out.setExpected(nb.value().stripTrailingZeros().toPlainString()
                + ("NONE".equals(nb.dimension()) ? "" : " (" + nb.dimension() + "基准)"));

        int cmp = na.value().compareTo(nb.value());
        boolean ok;
        switch (op) {
            case "EQ" -> {
                BigDecimal tolerance = nb.value().abs()
                        .multiply(new BigDecimal("0.000001"))
                        .max(new BigDecimal("0.000001"));
                ok = na.value().subtract(nb.value()).abs().compareTo(tolerance) <= 0;
            }
            case "NE" -> ok = cmp != 0;
            case "GT" -> ok = cmp > 0;
            case "GE" -> ok = cmp >= 0;
            case "LT" -> ok = cmp < 0;
            case "LE" -> ok = cmp <= 0;
            case "BETWEEN" -> {
                BigDecimal upperRaw = tryParse(node.getValue2());
                UnitConverter.Normalized nc = upperRaw == null ? null : converter.normalize(upperRaw, expectedUnit);
                if (nc == null) {
                    out.setState("UNKNOWN");
                    out.setReason("UNPARSEABLE");
                    out.setMessage("区间上界非法");
                    return;
                }
                BigDecimal low = nb.value().min(nc.value());
                BigDecimal high = nb.value().max(nc.value());
                ok = na.value().compareTo(low) >= 0 && na.value().compareTo(high) <= 0;
            }
            default -> {
                out.setState("UNKNOWN");
                out.setReason("UNPARSEABLE");
                out.setMessage("未知比较算子: " + op);
                return;
            }
        }
        out.setState(ok ? "TRUE" : "FALSE");
        out.setReason("NONE");
        out.setMessage(ok ? "满足判定" : "不满足判定");
    }

    private BigDecimal tryParse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String cleaned = text.replaceAll("[^0-9.\\-]", "");
        if (cleaned.isBlank() || "-".equals(cleaned) || ".".equals(cleaned)) {
            return null;
        }
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String describeExpected(ConditionNode node) {
        if (node.getNote() != null && !node.getNote().isBlank()) {
            return node.getNote();
        }
        if (node.getValue() == null) {
            return node.getOp();
        }
        return node.getOp() + " " + node.getValue() + (node.getUnit() == null ? "" : node.getUnit());
    }

    /** 供外部构造带零值的默认结果，避免各策略各写一份 */
    public static BigDecimal zero() {
        return ZERO;
    }
}
