package com.biaojing.engine.strategy;

import com.biaojing.domain.entity.LabelField;
import com.biaojing.engine.ConditionNode;
import com.biaojing.engine.EvalContext;
import com.biaojing.engine.StrategyHandler;
import com.biaojing.engine.UnitConverter;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * NRV% 计算与修约校验。
 * 参考值取 GB 28050 的 NRV 口径（按每 100g/100mL 折算到基准量）：
 * 能量 8400kJ、蛋白质 60g、脂肪 60g、碳水化合物 300g、钠 2g、饱和脂肪 20g。
 * 糖没有 NRV 参考值，因此不判百分比，直接给“需核实”，这是刻意的边界而不是漏实现。
 */
@Component
public class NrvStrategy implements StrategyHandler {

    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
    private static final BigDecimal TOLERANCE = new BigDecimal("1.0");

    @Override
    public String name() {
        return "NRV";
    }

    @Override
    public StrategyResult apply(EvalContext ctx, ConditionNode node) {
        String key = node.getField();
        LabelField field = ctx.get(key);
        if (field == null || field.getNumericValue() == null) {
            return StrategyResult.insufficient("(缺失)", "NRV 参考值",
                    "缺少营养素含量字段: " + key);
        }

        BigDecimal nrv = nrvBase(key);
        if (nrv == null) {
            return StrategyResult.unverifiable(field.getFieldValue(), "无 NRV 参考值",
                    "该营养素没有 NRV 参考值（如糖），不判定百分比，需人工确认标示方式");
        }

        LabelField declared = ctx.get(key + "_nrv");
        if (declared == null || declared.getNumericValue() == null) {
            return StrategyResult.insufficient(field.getFieldValue(), "NRV%",
                    "缺少 NRV% 标示值，无法比对");
        }

        UnitConverter converter = ctx.converter();
        BigDecimal base = "energy".equals(key)
                ? converter.toKj(field.getNumericValue(), field.getUnit())
                : converter.toGram(field.getNumericValue(), field.getUnit());

        if (base == null) {
            return StrategyResult.unverifiable(field.getFieldValue(), "NRV 基准",
                    "含量单位无法换算到 NRV 基准: " + field.getUnit());
        }

        BigDecimal expected = base.multiply(ONE_HUNDRED)
                .divide(nrv, 2, RoundingMode.HALF_UP);
        BigDecimal actual = declared.getNumericValue();
        boolean ok = expected.subtract(actual).abs().compareTo(TOLERANCE) <= 0;

        String expectedText = expected.setScale(0, RoundingMode.HALF_UP).toPlainString() + "%";
        String actualText = actual.setScale(0, RoundingMode.HALF_UP).toPlainString() + "%";
        String message = ok
                ? "NRV% 与含量换算一致（修约后）"
                : "NRV% 与含量换算不一致：按含量应为 " + expectedText;
        return StrategyResult.of(ok, actualText, expectedText, message);
    }

    private BigDecimal nrvBase(String key) {
        return switch (key) {
            case "energy" -> new BigDecimal("8400");
            case "protein" -> new BigDecimal("60");
            case "fat" -> new BigDecimal("60");
            case "carbohydrate" -> new BigDecimal("300");
            case "sodium" -> new BigDecimal("2");
            case "saturated_fat" -> new BigDecimal("20");
            default -> null;
        };
    }
}
