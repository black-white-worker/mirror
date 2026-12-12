package com.biaojing.recognition;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 坐标反算的回归测试。
 * 这是整条识别管线最容易“看着差不多但位置不对”的地方：
 * 缩放、透视、裁剪、压缩四步的顺序错一步，框就会整体偏移，而且不会报错。
 */
class ImageTransformTest {

    @Test
    @DisplayName("单位变换：处理图坐标就是原图坐标")
    void identity() {
        ImageTransform t = ImageTransform.identity(1000, 1400);
        ImageTransform.Point p = t.toOriginal(123, 456);
        assertThat(p.x()).isEqualTo(123);
        assertThat(p.y()).isEqualTo(456);
    }

    @Test
    @DisplayName("只缩放：原图 2000×2800 缩到 1000×1400，坐标乘 2 还原")
    void scaleOnly() {
        ImageTransform t = new ImageTransform(0.5, new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1},
                0, 0, 1.0, 2000, 2800);
        ImageTransform.Point p = t.toOriginal(100, 200);
        assertThat(p.x()).isEqualTo(200);
        assertThat(p.y()).isEqualTo(400);
    }

    @Test
    @DisplayName("裁剪加压缩：先除 k、再加裁剪偏移，顺序不能反")
    void cropAndCompress() {
        ImageTransform t = new ImageTransform(0.5, new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1},
                2, 3, 0.5, 2000, 2800);
        // 处理图 (26,53) → 除 k (52,106) → 加裁剪 (54,109) → 除缩放 (108,218)
        ImageTransform.Point p = t.toOriginal(26, 53);
        assertThat(p.x()).isEqualTo(108);
        assertThat(p.y()).isEqualTo(218);
    }

    @Test
    @DisplayName("透视矩阵：逆矩阵必须把矫正后的点送回原图")
    void perspectiveInverse() {
        double[] m = {2, 0, 10, 0, 2, 20, 0, 0, 1};
        ImageTransform t = new ImageTransform(1.0, m, 0, 0, 1.0, 1000, 1000);
        // 原图点 (100,100) 经 M 变为 (210,220)
        ImageTransform.Point p = t.toOriginal(210, 220);
        assertThat(p.x()).isCloseTo(100.0, within(0.001));
        assertThat(p.y()).isCloseTo(100.0, within(0.001));
    }

    @Test
    @DisplayName("四点框逐点映射，外接矩形覆盖所有点")
    void polygonAndBox() {
        ImageTransform t = new ImageTransform(0.5, new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1},
                0, 0, 1.0, 2000, 2800);
        List<ImageTransform.Point> poly = List.of(
                new ImageTransform.Point(10, 20),
                new ImageTransform.Point(110, 20),
                new ImageTransform.Point(110, 60),
                new ImageTransform.Point(10, 60));
        List<ImageTransform.Point> original = t.toOriginal(poly);
        assertThat(original.get(1).x()).isEqualTo(220);
        int[] box = t.toOriginalBox(poly);
        assertThat(box[0]).isEqualTo(20);
        assertThat(box[1]).isEqualTo(40);
        assertThat(box[2]).isEqualTo(200);
        assertThat(box[3]).isEqualTo(80);
    }

    private static org.assertj.core.data.Offset<Double> within(double v) {
        return org.assertj.core.data.Offset.offset(v);
    }
}
