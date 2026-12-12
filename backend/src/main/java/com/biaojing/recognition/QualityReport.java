package com.biaojing.recognition;

/**
 * 图像质量结论。低于阈值时直接提示重拍，不把糊图送 OCR 浪费额度。
 *
 * @param blurScore  拉普拉斯方差，越小越糊
 * @param glareRatio 过曝像素占比，反光的主要指标
 * @param darkRatio  过暗像素占比，遮挡/欠曝的代理指标
 * @param tiltAngle  标签上边缘相对水平线的角度（绝对值）
 * @param passed     是否达到可识别门槛
 * @param advice     给用户看的一句话
 */
public record QualityReport(double blurScore, double glareRatio, double darkRatio,
                            double tiltAngle, boolean passed, String advice) {

    public static QualityReport ok() {
        return new QualityReport(999, 0, 0, 0, true, "图像质量可用于识别");
    }

    public static QualityReport reject(String advice) {
        return new QualityReport(0, 0, 0, 0, false, advice);
    }
}
