package com.biaojing.engine;

import com.biaojing.domain.entity.LabelField;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次规则求值的上下文：字段索引 + 单位换算器 + 品类 + 置信度阈值。
 * 规则之间不共享状态，批量核对时每条规则一份，避免串味。
 */
public class EvalContext {

    /** 未显式给阈值时的默认值，与 application.yml 保持一致 */
    public static final double DEFAULT_THRESHOLD = 0.85;

    private final Map<String, LabelField> fields = new HashMap<>();
    private final UnitConverter converter;
    private final String category;
    private final double confidenceThreshold;

    public EvalContext(List<LabelField> fieldList, UnitConverter converter, String category) {
        this(fieldList, converter, category, DEFAULT_THRESHOLD);
    }

    public EvalContext(List<LabelField> fieldList, UnitConverter converter, String category,
                       double confidenceThreshold) {
        this.converter = converter;
        this.category = category;
        this.confidenceThreshold = confidenceThreshold;
        if (fieldList != null) {
            for (LabelField f : fieldList) {
                if (f.getFieldKey() != null) {
                    fields.put(f.getFieldKey(), f);
                }
            }
        }
    }

    public LabelField get(String key) {
        return key == null ? null : fields.get(key);
    }

    public boolean has(String key) {
        LabelField f = get(key);
        return f != null && f.getFieldValue() != null && !f.getFieldValue().isBlank();
    }

    public BigDecimal numeric(String key) {
        LabelField f = get(key);
        return f == null ? null : f.getNumericValue();
    }

    public UnitConverter converter() {
        return converter;
    }

    public String category() {
        return category;
    }

    public double confidenceThreshold() {
        return confidenceThreshold;
    }

    /**
     * 置信度不足：字段有值，但还没低到"当作没识别出来"。
     * 这种情况不能判通过，也不能判不一致，只能抬到"需核实"。
     * 人工改过的字段 confidence=1，天然跳过这条。
     */
    public boolean lowConfidence(String key) {
        LabelField f = get(key);
        if (f == null || f.getConfidence() == null) {
            return false;
        }
        return f.getConfidence().doubleValue() < confidenceThreshold;
    }

    public double confidence(String key) {
        LabelField f = get(key);
        return f == null || f.getConfidence() == null ? 1.0 : f.getConfidence().doubleValue();
    }
}
