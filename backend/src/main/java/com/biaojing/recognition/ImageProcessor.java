package com.biaojing.recognition;

import com.biaojing.common.BizException;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.imaging.ImageMetadataReader;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfInt;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;
import org.springframework.stereotype.Component;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * 图片准备：EXIF 方向 → 原图落盘 → 缩放 → 质量判断 → 四点定位 → 透视矫正 → 裁剪压缩。
 *
 * <p>三条硬约束：</p>
 * <ol>
 *   <li>原图字节不参与任何计算，只作为证据源头落盘；</li>
 *   <li>轮廓找不准时不硬矫正，直接走“原图识别”降级，并在结果里标记未矫正；</li>
 *   <li>质量不合格在调用 OCR 之前就返回，避免糊图浪费额度。</li>
 * </ol>
 */
@Component
public class ImageProcessor {
    /** 处理副本长边上限 */
    public static final int LONG_EDGE = 2000;
    /** 送 OCR 图的目标上限，超过就降质量或缩尺寸 */
    public static final int TARGET_MAX_BYTES = 400 * 1024;

    private static final double MIN_AREA_RATIO = 0.12;
    private static final double MIN_BLUR = 35.0;
    // 白底标签本身就可能接近纯白，过曝阈值取“几乎整张图都白”，避免把正常白底判成反光；
    // 局部反光交给字段置信度与人工确认兜底。
    private static final double MAX_GLARE = 0.80;
    private static final double MAX_DARK = 0.45;
    private static final double MAX_TILT = 30.0;

    /**
     * 准备一张标签照片。
     *
     * @param original 原图字节
     * @return 送 OCR 图与完整变换；质量不合格时 quality.passed=false，调用方应停止 OCR
     */
    public PreparedImage prepare(byte[] original) {
        if (original == null || original.length == 0) {
            throw new BizException(400, "图片为空");
        }
        Map<String, Long> stages = new LinkedHashMap<>();
        long t0 = System.currentTimeMillis();

        if (!OpenCvSupport.available()) {
            return prepareWithoutOpenCv(original, stages, t0);
        }

        MatOfByte raw = new MatOfByte(original);
        Mat src = Imgcodecs.imdecode(raw, Imgcodecs.IMREAD_COLOR);
        if (src.empty()) {
            throw new BizException(400, "无法解析图片，请上传 JPG 或 PNG");
        }
        stages.put("decode", System.currentTimeMillis() - t0);

        long t1 = System.currentTimeMillis();
        src = applyExifOrientation(original, src);
        stages.put("orient", System.currentTimeMillis() - t1);

        int originalWidth = src.cols();
        int originalHeight = src.rows();

        long t2 = System.currentTimeMillis();
        double scale = Math.min(1.0, LONG_EDGE / (double) Math.max(originalWidth, originalHeight));
        Mat scaled = new Mat();
        Imgproc.resize(src, scaled, new Size(Math.round(originalWidth * scale),
                Math.round(originalHeight * scale)), 0, 0, Imgproc.INTER_AREA);
        stages.put("resize", System.currentTimeMillis() - t2);

        long t3 = System.currentTimeMillis();
        Mat gray = new Mat();
        Imgproc.cvtColor(scaled, gray, Imgproc.COLOR_BGR2GRAY);
        Quad quad = detectQuad(gray);
        QualityReport quality = assess(gray, quad, scaled.cols(), scaled.rows());
        stages.put("quality", System.currentTimeMillis() - t3);

        long t4 = System.currentTimeMillis();
        Rectified rectified = null;
        String degradeReason = null;
        if (!quality.passed()) {
            degradeReason = quality.advice();
        } else if (quad == null) {
            degradeReason = "未找到标签轮廓，已按原图直接识别";
        } else {
            rectified = rectify(scaled, quad);
            if (rectified == null) {
                degradeReason = "透视矫正失败，已按原图直接识别";
            }
        }
        stages.put("rectify", System.currentTimeMillis() - t4);

        Mat working = rectified == null ? gray : rectified.image();
        int workingWidth = working.cols();
        int workingHeight = working.rows();
        int cropX = rectified == null ? 0 : rectified.cropX();
        int cropY = rectified == null ? 0 : rectified.cropY();
        double[] matrix = rectified == null
                ? new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1}
                : rectified.matrix();

        long t5 = System.currentTimeMillis();
        Compressed compressed = compress(working);
        stages.put("compress", System.currentTimeMillis() - t5);

        double compressRatio = compressed.width / (double) workingWidth;
        ImageTransform transform = new ImageTransform(scale, matrix, cropX, cropY, compressRatio,
                originalWidth, originalHeight);

        boolean ok = quality.passed() && rectified != null;
        return new PreparedImage(original, compressed.bytes, transform, quality, ok, degradeReason,
                compressed.width, compressed.height, stages);
    }

    // ------------------------------------------------------------------ 质量

    /**
     * 质量判断必须在矫正之前：糊图、反光、过暗、倾斜超过 30° 直接提示重拍。
     * 白底标签本身接近高光，所以反光阈值取“接近纯白且占比极高”，避免把正常白底判成反光。
     */
    QualityReport assess(Mat gray, Quad quad, int width, int height) {
        Mat lap = new Mat();
        Imgproc.Laplacian(gray, lap, CvType.CV_64F);
        org.opencv.core.MatOfDouble mean = new org.opencv.core.MatOfDouble();
        org.opencv.core.MatOfDouble std = new org.opencv.core.MatOfDouble();
        Core.meanStdDev(lap, mean, std);
        double blur = std.get(0, 0)[0] * std.get(0, 0)[0];

        int total = width * height;
        int glare = 0;
        int dark = 0;
        byte[] buf = new byte[(int) gray.total()];
        gray.get(0, 0, buf);
        for (byte b : buf) {
            int v = b & 0xFF;
            if (v >= 255) {
                glare++;
            } else if (v <= 20) {
                dark++;
            }
        }
        double glareRatio = total == 0 ? 0 : glare / (double) total;
        double darkRatio = total == 0 ? 0 : dark / (double) total;
        double tilt = quad == null ? 0 : Math.abs(quad.tiltDegrees());

        String advice = "图像质量可用于识别";
        boolean passed = true;
        if (blur < MIN_BLUR) {
            passed = false;
            advice = "图像模糊，请对焦后重拍";
        } else if (glareRatio > MAX_GLARE) {
            passed = false;
            advice = "反光面积过大，请避开直射光重拍";
        } else if (darkRatio > MAX_DARK) {
            passed = false;
            advice = "画面过暗或有遮挡，请在均匀光下重拍";
        } else if (tilt > MAX_TILT) {
            passed = false;
            advice = "标签倾斜超过 30°，请尽量正对拍摄";
        }
        return new QualityReport(round(blur), round(glareRatio), round(darkRatio), round(tilt),
                passed, advice);
    }

    // ------------------------------------------------------------------ 四点定位

    /** 轮廓候选：面积占比够大、四边近似、长宽比像标签，取面积最大者 */
    Quad detectQuad(Mat gray) {
        Mat edges = new Mat();
        Imgproc.GaussianBlur(gray, edges, new Size(3, 3), 0);
        Imgproc.Canny(edges, edges, 50, 150);

        List<MatOfPoint> contours = new ArrayList<>();
        Imgproc.findContours(edges, contours, new Mat(), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE);
        double imageArea = gray.cols() * gray.rows();
        Quad best = null;
        double bestArea = 0;
        for (MatOfPoint contour : contours) {
            double area = Imgproc.contourArea(contour);
            if (area < imageArea * MIN_AREA_RATIO || area <= bestArea) {
                continue;
            }
            MatOfPoint2f curve = new MatOfPoint2f(contour.toArray());
            MatOfPoint2f approx = new MatOfPoint2f();
            Imgproc.approxPolyDP(curve, approx, 0.02 * Imgproc.arcLength(curve, true), true);
            Point[] pts = approx.toArray();
            if (pts.length != 4 || !Imgproc.isContourConvex(new MatOfPoint(pts))) {
                continue;
            }
            Quad quad = Quad.of(pts);
            double ratio = quad.width() / Math.max(1, quad.height());
            if (ratio < 0.30 || ratio > 3.2) {
                continue;
            }
            best = quad;
            bestArea = area;
        }
        return best;
    }

    private Rectified rectify(Mat src, Quad quad) {
        try {
            int width = (int) Math.round(Math.max(quad.widthTop(), quad.widthBottom()));
            int height = (int) Math.round(Math.max(quad.heightLeft(), quad.heightRight()));
            if (width < 80 || height < 80) {
                return null;
            }
            MatOfPoint2f srcPts = new MatOfPoint2f(quad.tl(), quad.tr(), quad.br(), quad.bl());
            MatOfPoint2f dstPts = new MatOfPoint2f(
                    new Point(0, 0), new Point(width - 1, 0),
                    new Point(width - 1, height - 1), new Point(0, height - 1));
            Mat matrix = Imgproc.getPerspectiveTransform(srcPts, dstPts);
            Mat warped = new Mat();
            Imgproc.warpPerspective(src, warped, matrix, new Size(width, height));

            // 裁掉 2px 黑边，裁剪原点记入变换，反算时要加回来
            int cropX = 2;
            int cropY = 2;
            int cropW = Math.max(1, width - 4);
            int cropH = Math.max(1, height - 4);
            Mat cropped = new Mat(warped, new org.opencv.core.Rect(cropX, cropY, cropW, cropH));

            double[] m = new double[9];
            matrix.get(0, 0, m);
            return new Rectified(cropped, m, cropX, cropY);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ 压缩

    /**
     * 目标 200–400KB：先降 JPEG 质量（85→75→65），仍超限再按 0.85 缩尺寸；
     * 压缩系数 k 记录最终缩小的比例，坐标反算必须除它。
     */
    Compressed compress(Mat image) {
        Mat current = image;
        double k = 1.0;
        for (int attempt = 0; attempt < 4; attempt++) {
            int[] qualities = attempt == 0 ? new int[]{85, 75, 65} : new int[]{80};
            for (int q : qualities) {
                byte[] bytes = encode(current, q);
                if (bytes.length <= TARGET_MAX_BYTES) {
                    return new Compressed(bytes, current.cols(), current.rows(), k);
                }
            }
            Mat smaller = new Mat();
            Imgproc.resize(current, smaller, new Size(current.cols() * 0.85, current.rows() * 0.85),
                    0, 0, Imgproc.INTER_AREA);
            current = smaller;
            k *= 0.85;
            if (current.cols() < 400 || current.rows() < 400) {
                break;
            }
        }
        byte[] bytes = encode(current, 60);
        return new Compressed(bytes, current.cols(), current.rows(), k);
    }

    private byte[] encode(Mat image, int quality) {
        MatOfByte out = new MatOfByte();
        Imgcodecs.imencode(".jpg", image, out, new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, quality));
        return out.toArray();
    }

    // ------------------------------------------------------------------ EXIF

    private Mat applyExifOrientation(byte[] bytes, Mat src) {
        int orientation = exifOrientation(bytes);
        Mat out = new Mat();
        switch (orientation) {
            case 2 -> Core.flip(src, out, 1);
            case 3 -> Core.rotate(src, out, Core.ROTATE_180);
            case 4 -> Core.flip(src, out, 0);
            case 6 -> Core.rotate(src, out, Core.ROTATE_90_CLOCKWISE);
            case 8 -> Core.rotate(src, out, Core.ROTATE_90_COUNTERCLOCKWISE);
            default -> {
                return src;
            }
        }
        return out;
    }

    private int exifOrientation(byte[] bytes) {
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
            ExifIFD0Directory dir = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
            if (dir != null && dir.containsTag(ExifIFD0Directory.TAG_ORIENTATION)) {
                return dir.getInt(ExifIFD0Directory.TAG_ORIENTATION);
            }
        } catch (Exception ignore) {
            // 无 EXIF 或解析失败按正常方向处理，不阻断上传
        }
        return 1;
    }

    // ------------------------------------------------------------------ 无 OpenCV 降级

    private PreparedImage prepareWithoutOpenCv(byte[] original, Map<String, Long> stages, long t0) {
        try {
            BufferedImage src = ImageIO.read(new ByteArrayInputStream(original));
            if (src == null) {
                throw new BizException(400, "无法解析图片，请上传 JPG 或 PNG");
            }
            stages.put("decode", System.currentTimeMillis() - t0);
            double scale = Math.min(1.0, LONG_EDGE / (double) Math.max(src.getWidth(), src.getHeight()));
            int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
            int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
            BufferedImage scaled = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = scaled.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(src, 0, 0, w, h, null);
            g.dispose();

            // 简单梯度方差作为模糊度代理；没有轮廓定位，倾斜未知
            double blur = gradientVariance(scaled);
            QualityReport quality = blur < 8
                    ? QualityReport.reject("图像模糊，请对焦后重拍")
                    : new QualityReport(round(blur), 0, 0, 0, true, "未加载 OpenCV，已按原图直接识别");

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(scaled, "jpg", out);
            ImageTransform transform = new ImageTransform(scale,
                    new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1}, 0, 0, 1.0,
                    src.getWidth(), src.getHeight());
            stages.put("compress", System.currentTimeMillis() - t0);
            return new PreparedImage(original, out.toByteArray(), transform, quality, false,
                    "OpenCV 不可用（" + OpenCvSupport.error() + "），已按原图直接识别",
                    w, h, stages);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(400, "图片处理失败: " + e.getMessage());
        }
    }

    private double gradientVariance(BufferedImage image) {
        long sum = 0;
        long sumSq = 0;
        int count = 0;
        for (int y = 1; y < image.getHeight(); y++) {
            for (int x = 1; x < image.getWidth(); x++) {
                int p = image.getRGB(x, y) & 0xFF;
                int left = image.getRGB(x - 1, y) & 0xFF;
                int up = image.getRGB(x, y - 1) & 0xFF;
                int gx = p - left;
                int gy = p - up;
                int mag = Math.abs(gx) + Math.abs(gy);
                sum += mag;
                sumSq += (long) mag * mag;
                count++;
            }
        }
        if (count == 0) {
            return 0;
        }
        double mean = sum / (double) count;
        return sumSq / (double) count - mean * mean;
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    // ------------------------------------------------------------------ 内部结构

    record Compressed(byte[] bytes, int width, int height, double ratio) {
    }

    record Rectified(Mat image, double[] matrix, int cropX, int cropY) {
    }

    /**
     * 标签四边形。角点顺序固定为左上、右上、右下、左下，
     * 顺序错一个，透视矫正就会把标签翻面。
     */
    record Quad(Point tl, Point tr, Point br, Point bl) {

        static Quad of(Point[] pts) {
            Point tl = null, tr = null, br = null, bl = null;
            double minSum = Double.MAX_VALUE, maxSum = -Double.MAX_VALUE;
            double minDiff = Double.MAX_VALUE, maxDiff = -Double.MAX_VALUE;
            for (Point p : pts) {
                double sum = p.x + p.y;
                double diff = p.x - p.y;
                if (sum < minSum) {
                    minSum = sum;
                    tl = p;
                }
                if (sum > maxSum) {
                    maxSum = sum;
                    br = p;
                }
                if (diff > maxDiff) {
                    maxDiff = diff;
                    tr = p;
                }
                if (diff < minDiff) {
                    minDiff = diff;
                    bl = p;
                }
            }
            return new Quad(tl, tr, br, bl);
        }

        double widthTop() {
            return distance(tl, tr);
        }

        double widthBottom() {
            return distance(bl, br);
        }

        double heightLeft() {
            return distance(tl, bl);
        }

        double heightRight() {
            return distance(tr, br);
        }

        double width() {
            return Math.max(widthTop(), widthBottom());
        }

        double height() {
            return Math.max(heightLeft(), heightRight());
        }

        double tiltDegrees() {
            return Math.toDegrees(Math.atan2(tr.y - tl.y, tr.x - tl.x));
        }

        private static double distance(Point a, Point b) {
            return Math.hypot(a.x - b.x, a.y - b.y);
        }
    }
}
