package com.biaojing.ocr;

import java.util.List;

/**
 * 图像识别结果。注意三件事必须同时返回：字段、坐标、置信度。
 * 只有一段文字的结果不能进判定层，这是“图像证据链”的底线。
 */
public record OcrResult(String provider, String rawText, List<OcrField> fields, String warning) {

    public record OcrField(String fieldKey, String fieldLabel, String fieldValue, String unit,
                           Double confidence, Integer bboxX, Integer bboxY,
                           Integer bboxW, Integer bboxH) {
    }
}
