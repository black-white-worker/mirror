package com.biaojing.recognition;

import java.util.List;

/**
 * OCR 表格结果（营养表单独识别）。
 * rows 按行列原样保留，单元格文本不再二次拆分，便于回溯到云厂商原始 JSON。
 */
public record OcrTable(List<List<String>> rows, List<ImageTransform.Point> polygon) {
}
