package com.biaojing.recognition;

import java.util.List;

/**
 * OCR 原始文字块。坐标点顺序为左上、右上、右下、左下。
 * 云厂商、本地模型、预置结果都先归一成这个结构，再进入结构化层。
 */
public record OcrWord(String text, double confidence, List<ImageTransform.Point> polygon) {
}
