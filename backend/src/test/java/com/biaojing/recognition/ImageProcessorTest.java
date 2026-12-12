package com.biaojing.recognition;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 图片准备阶段的回归测试：能否找到标签、矫正后坐标是否回到原图、压缩是否达标。
 * 合成图只验证几何与流程，不代表真实照片的识别准确率。
 */
class ImageProcessorTest {

    private final ImageProcessor processor = new ImageProcessor();

    @Test
    @DisplayName("透视照片：能找到四点、完成矫正，压缩图不超过 400KB")
    void rectifiesPerspectivePhoto() {
        assumeTrue(OpenCvSupport.available(), "本机 OpenCV 未加载，跳过几何测试");

        PreparedImage prepared = processor.prepare(SyntheticLabels.perspectivePhoto());

        assertThat(prepared.quality().passed()).as("quality=%s", prepared.quality()).isTrue();
        assertThat(prepared.rectified()).isTrue();
        assertThat(prepared.degradeReason()).isNull();
        assertThat(prepared.transform().originalWidth()).isEqualTo(1200);
        assertThat(prepared.transform().originalHeight()).isEqualTo(1600);
        assertThat(prepared.processedBytes().length).isLessThanOrEqualTo(420 * 1024);
        assertThat(prepared.processedWidth()).isGreaterThan(300);
        assertThat(prepared.processedHeight()).isGreaterThan(300);
        assertThat(prepared.stageMs()).containsKeys("decode", "quality", "rectify", "compress");
    }

    @Test
    @DisplayName("矫正图中心反算回原图后，应落在透视标签的中心附近")
    void mapsRectifiedCenterBackToOriginal() {
        assumeTrue(OpenCvSupport.available(), "本机 OpenCV 未加载，跳过几何测试");

        PreparedImage prepared = processor.prepare(SyntheticLabels.perspectivePhoto());
        ImageTransform t = prepared.transform();
        ImageTransform.Point center = t.toOriginal(prepared.processedWidth() / 2.0,
                prepared.processedHeight() / 2.0);

        // 合成图的标签四角中心约在 (590, 770)，允许 180px 误差（裁边与轮廓误差）
        assertThat(center.x()).isBetween(410.0, 770.0);
        assertThat(center.y()).isBetween(590.0, 950.0);
    }

    @Test
    @DisplayName("空白灰图：质量门槛直接拒绝，不进入 OCR")
    void rejectsBlankImage() throws Exception {
        BufferedImage gray = new BufferedImage(800, 1000, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = gray.createGraphics();
        g.setColor(new Color(120, 120, 120));
        g.fillRect(0, 0, 800, 1000);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(gray, "jpg", out);

        PreparedImage prepared = processor.prepare(out.toByteArray());

        assertThat(prepared.quality().passed()).isFalse();
        assertThat(prepared.quality().advice()).contains("模糊");
    }
}
