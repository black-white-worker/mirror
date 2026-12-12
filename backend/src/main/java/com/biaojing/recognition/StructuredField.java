package com.biaojing.recognition;

import java.math.BigDecimal;
import java.util.List;

/**
 * 结构化字段：识别层的最终产物，也是规则引擎的唯一输入。
 *
 * @param fieldKey    稳定字段编码（net_content/ingredient_text/energy/...）
 * @param fieldLabel  中文名
 * @param rawText     命中的原始文本片段，保留给人工核对
 * @param fieldValue  归一化后的值（日期 2027-02-10、净含量 200g）
 * @param unit        单位
 * @param numericValue 数值型字段的数值，非数值为 null
 * @param confidence  该字段的置信度（取证据块的最小值，保守）
 * @param polygon     送 OCR 图坐标系下的四点框，入库前必须映射回原图
 */
public record StructuredField(String fieldKey, String fieldLabel, String rawText, String fieldValue,
                              String unit, BigDecimal numericValue, double confidence,
                              List<ImageTransform.Point> polygon) {
}
