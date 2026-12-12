package com.biaojing.recognition;

import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/**
 * 测试用合成标签照片：白底标签 + 灰底桌面 + 透视摆放。
 * 不是“真实照片”，只用于验证几何链路、坐标映射与降级分支；
 * 真实准确率必须用 40 张实拍照片另测，不能拿这个冒充。
 */
final class SyntheticLabels {

    private SyntheticLabels() {
    }

    /** 干净的正视标签，用于预设字段与结构化的单元测试 */
    static byte[] flatLabel() {
        BufferedImage img = drawLabel(900, 1200);
        return jpeg(img, 0.95);
    }

    /** 带桌面背景、轻微透视的“照片”，用于矫正与坐标反算测试 */
    static byte[] perspectivePhoto() {
        OpenCvSupport.available();
        Mat label = Imgcodecs.imdecode(new MatOfByte(flatLabel()), Imgcodecs.IMREAD_COLOR);
        Mat scene = new Mat(1600, 1200, label.type(), new Scalar(118, 116, 112));
        // 桌面加一点噪声与暗角，避免纯色导致 Canny 只有标签一个轮廓之外的干扰
        Mat noise = new Mat(scene.size(), scene.type(), new Scalar(0, 0, 0));
        Core.randu(noise, 0, 18);
        Core.add(scene, noise, scene);

        MatOfPoint2f src = new MatOfPoint2f(new Point(0, 0), new Point(label.cols() - 1, 0),
                new Point(label.cols() - 1, label.rows() - 1), new Point(0, label.rows() - 1));
        MatOfPoint2f dst = new MatOfPoint2f(new Point(190, 230), new Point(980, 168),
                new Point(1040, 1310), new Point(138, 1372));
        Mat matrix = Imgproc.getPerspectiveTransform(src, dst);
        Mat warped = new Mat();
        Imgproc.warpPerspective(label, warped, matrix, scene.size());

        Mat mask = new Mat(label.size(), org.opencv.core.CvType.CV_8UC1, new Scalar(255));
        Mat warpedMask = new Mat();
        Imgproc.warpPerspective(mask, warpedMask, matrix, scene.size());
        warped.copyTo(scene, warpedMask);

        MatOfByte out = new MatOfByte();
        Imgcodecs.imencode(".jpg", scene, out,
                new org.opencv.core.MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, 90));
        return out.toArray();
    }

    /** 故意模糊的照片，用于质量门槛测试 */
    static byte[] blurryPhoto() {
        Mat src = Imgcodecs.imdecode(new MatOfByte(perspectivePhoto()), Imgcodecs.IMREAD_COLOR);
        Mat blurred = new Mat();
        Imgproc.GaussianBlur(src, blurred, new Size(31, 31), 12);
        MatOfByte out = new MatOfByte();
        Imgcodecs.imencode(".jpg", blurred, out,
                new org.opencv.core.MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, 80));
        return out.toArray();
    }

    private static BufferedImage drawLabel(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(248, 247, 242));
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(35, 35, 35));

        line(g, "产品名称：酥皮桃酥", 0.035, 34);
        line(g, "净含量：200g", 0.095, 28);
        line(g, "配料：小麦粉、白砂糖、植物油、鸡蛋、食用盐、", 0.165, 18);
        line(g, "食品添加剂（碳酸氢钠）、零添加防腐剂", 0.195, 18);
        line(g, "生产日期：2027-02-10", 0.285, 24);
        line(g, "保质期：6个月", 0.285, 24, 0.56);
        line(g, "致敏物质提示：含有小麦、蛋类", 0.345, 22);
        line(g, "贮存条件：阴凉干燥处", 0.405, 22);
        line(g, "生产者：山东泰安某食品有限公司", 0.465, 22);
        line(g, "营养成分表", 0.545, 30);
        line(g, "能量 2100kJ", 0.615, 22, 0.08);
        line(g, "蛋白质 6.5g", 0.665, 22, 0.08);
        line(g, "脂肪 24.0g", 0.715, 22, 0.08);
        line(g, "碳水化合物 62.0g", 0.765, 22, 0.08);
        line(g, "钠 320mg", 0.815, 22, 0.08);
        line(g, "饱和脂肪 9.0g", 0.865, 22, 0.08);

        g.setColor(new Color(90, 90, 90));
        g.drawRect(6, 6, w - 12, h - 12);
        g.dispose();
        return img;
    }

    private static void line(Graphics2D g, String text, double yRatio, int size) {
        line(g, text, yRatio, size, 0.06);
    }

    private static void line(Graphics2D g, String text, double yRatio, int size, double xRatio) {
        g.setFont(new Font("Microsoft YaHei", Font.PLAIN, size));
        g.drawString(text, (int) (xRatio * 900), (int) (yRatio * 1200) + size);
    }

    private static byte[] jpeg(BufferedImage img, double quality) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "jpg", out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
