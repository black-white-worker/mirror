package com.biaojing.enums;

/**
 * 四状态。全站唯一口径，报告页、矩阵、diff、导出都用它，不允许各处自定义。
 *
 * PASSED       已通过      条件求值为真
 * MISMATCH     不一致      条件求值为假，可指向原图证据
 * NEED_VERIFY  需核实      字段有值但无法判定（解析失败、量纲不一致、置信度不足）
 * INSUFFICIENT 信息不足    缺字段，无法判定
 */
public enum CheckStatus {

    PASSED("已通过"),
    MISMATCH("不一致"),
    NEED_VERIFY("需核实"),
    INSUFFICIENT("信息不足");

    private final String label;

    CheckStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public static CheckStatus of(String name) {
        if (name == null) {
            return INSUFFICIENT;
        }
        String key = name.trim();
        for (CheckStatus s : values()) {
            // 同时接受英文枚举名与中文标签，避免前端回传“不一致”这类文案时静默降级
            if (s.name().equalsIgnoreCase(key) || s.label.equals(key)) {
                return s;
            }
        }
        return INSUFFICIENT;
    }
}
