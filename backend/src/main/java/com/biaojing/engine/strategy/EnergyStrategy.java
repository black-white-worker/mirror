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
 * 能量值换算校验：能量 ≈ 蛋白质×17 + 脂肪×37 + 碳水化合物×17（kJ/g）。
 * GB 28050 允许误差，这里取 ±20%，与公开口径一致，不作为判定依据之外的扩展。
 */
@Component
public class EnergyStrategy implements StrategyHandler {

    private static final BigDecimal P_FACTOR = new BigDecimal("17");
    private static final BigDecimal F_FACTOR = new BigDecimal("37");
    private static final BigDecimal C_FACTOR = new BigDecimal("17");
    private static final BigDecimal TOLERANCE_RATE = new BigDecimal("0.20");

    @Override
    public String name() {
        return "ENERGY";
    }

    @Override
    public StrategyResult apply(EvalContext ctx, ConditionNode node) {
        LabelField energy = ctx.get("energy");
        if (energy == null || energy.getNumericValue() == null) {
            return StrategyResult.insufficient("(缺失)", "能量标示值", "缺少能量字段，无法换算校验");
        }

        BigDecimal protein = gram(ctx, "protein");
        BigDecimal fat = gram(ctx, "fat");
        BigDecimal carb = gram(ctx, "carbohydrate");
        if (protein == null || fat == null || carb == null) {
            return StrategyResult.insufficient("(部分缺失)", "蛋白质/脂肪/碳水化合物",
                    "三大营养素未标示齐全，无法反算能量");
        }

        UnitConverter converter = ctx.converter();
        BigDecimal declared = converter.toKj(energy.getNumericValue(), energy.getUnit());
        if (declared == null) {
            return StrategyResult.unverifiable(energy.getFieldValue(), "kJ",
                    "能量单位无法换算到千焦: " + energy.getUnit());
        }

        BigDecimal computed = protein.multiply(P_FACTOR)
                .add(fat.multiply(F_FACTOR))
                .add(carb.multiply(C_FACTOR));

        String computedText = computed.setScale(0, RoundingMode.HALF_UP).toPlainString() + "kJ";
        String declaredText = declared.setScale(0, RoundingMode.HALF_UP).toPlainString() + "kJ";

        if (computed.compareTo(BigDecimal.ZERO) <= 0) {
            return StrategyResult.unverifiable(declaredText, computedText,
                    "三大营养素合计为 0，无法计算允差");
        }

        BigDecimal diffRate = declared.subtract(computed).abs()
                .divide(computed, 4, RoundingMode.HALF_UP);
        boolean ok = diffRate.compareTo(TOLERANCE_RATE) <= 0;

        BigDecimal percent = diffRate.multiply(new BigDecimal("100")).setScale(1, RoundingMode.HALF_UP);
        String message = ok
                ? "能量与三大营养素换算一致（偏差 " + percent + "%）"
                : "能量与三大营养素换算偏差 " + percent + "%，超过 20% 允差";
        return StrategyResult.of(ok, declaredText, "≈ " + computedText, message);
    }

    private BigDecimal gram(EvalContext ctx, String key) {
        LabelField f = ctx.get(key);
        if (f == null || f.getNumericValue() == null) {
            return null;
        }
        return ctx.converter().toGram(f.getNumericValue(), f.getUnit());
    }
}
