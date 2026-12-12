package com.biaojing.recognition;

import java.util.Map;

/**
 * 图片准备阶段的产物：原图、送 OCR 的压缩图、几何变换、质量结论与各阶段耗时。
 * 这一层不碰数据库，便于单测直接用内存图片跑完整条链路。
 *
 * @param originalBytes  原图字节（未经任何处理，作为证据源头）
 * @param processedBytes 实际送 OCR 的 JPEG 字节
 * @param transform      原图到送 OCR 图的完整变换
 * @param quality        质量结论
 * @param rectified      是否成功做了透视矫正
 * @param degradeReason  未矫正/降级原因，正常矫正时为 null
 * @param processedWidth 送 OCR 图宽
 * @param processedHeight 送 OCR 图高
 * @param stageMs        阶段耗时（decode/orient/resize/quality/rectify/crop/compress）
 */
public record PreparedImage(byte[] originalBytes, byte[] processedBytes, ImageTransform transform,
                            QualityReport quality, boolean rectified, String degradeReason,
                            int processedWidth, int processedHeight, Map<String, Long> stageMs) {
}
