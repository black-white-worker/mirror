package com.biaojing.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 判定相关的可调参数，集中一处。
 * 置信度阈值单独拎出来，是因为它同时影响单条规则、策略算子、批量矩阵，
 * 散在各处很容易出现"报告说通过、矩阵说需核实"的自相矛盾。
 */
@Component
public class JudgeSettings {

    private final double confidenceThreshold;
    private final String implementDate;

    public JudgeSettings(@Value("${app.check.confidence-threshold:0.85}") double confidenceThreshold,
                         @Value("${app.check.implement-date:2027-03-16}") String implementDate) {
        this.confidenceThreshold = confidenceThreshold;
        this.implementDate = implementDate;
    }

    public double confidenceThreshold() {
        return confidenceThreshold;
    }

    public String implementDate() {
        return implementDate;
    }
}
