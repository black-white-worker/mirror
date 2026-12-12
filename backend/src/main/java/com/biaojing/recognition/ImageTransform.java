package com.biaojing.recognition;

import java.util.ArrayList;
import java.util.List;

/**
 * 一次识别从原图到送 OCR 的完整几何变换。
 *
 * <p>正向链路固定为四步：原图 → 等比缩放 s → 透视矩阵 M → 裁剪偏移 c → 压缩系数 k。
 * 云 OCR 返回的坐标属于最后那张图，因此反算必须严格倒序：
 * 先除 k、再加裁剪偏移、再过 M 的逆矩阵、最后除 s。</p>
 *
 * <p>整个系统只允许存在这一份变换对象：字段坐标一产生就立刻映射回原图再入库，
 * 前端、报告、导出永远只读原图坐标。任何页面各算一遍都会出现“看着差不多但位置不对”的静默错误。</p>
 *
 * @param scale          原图到处理图（长边 2000）的等比缩放比例
 * @param matrix         3×3 透视矩阵（行主序），把缩放后的坐标映射到矫正图坐标；未矫正时为单位阵
 * @param cropX          矫正图裁剪原点的 x 偏移
 * @param cropY          矫正图裁剪原点的 y 偏移
 * @param compressRatio  裁剪图到最终送 OCR 图的压缩比例（只缩不放）
 * @param originalWidth  原图宽
 * @param originalHeight 原图高
 */
public record ImageTransform(double scale, double[] matrix, double cropX, double cropY,
                             double compressRatio, int originalWidth, int originalHeight) {

    /** 原图坐标系中的一个点 */
    public record Point(double x, double y) {
    }

    public static ImageTransform identity(int width, int height) {
        return new ImageTransform(1.0, new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1},
                0, 0, 1.0, width, height);
    }

    /**
     * 把送 OCR 图上的坐标反算回原图坐标。
     * 顺序不能改：k → 裁剪 → M 的逆 → s。
     */
    public Point toOriginal(double x, double y) {
        double k = compressRatio <= 0 ? 1.0 : compressRatio;
        double px = x / k + cropX;
        double py = y / k + cropY;

        double[] inv = invert(matrix);
        double sx = inv[0] * px + inv[1] * py + inv[2];
        double sy = inv[3] * px + inv[4] * py + inv[5];
        // 齐次坐标的 w，透视矩阵最后一行不为 [0,0,1] 时必须除
        double w = inv[6] * px + inv[7] * py + inv[8];
        if (Math.abs(w) > 1e-12) {
            sx /= w;
            sy /= w;
        }

        double s = scale <= 0 ? 1.0 : scale;
        return new Point(clamp(sx / s, originalWidth), clamp(sy / s, originalHeight));
    }

    /** 字段框是四点多边形，逐点反算，禁止只映射左上角再按比例推其余点 */
    public List<Point> toOriginal(List<Point> polygon) {
        List<Point> out = new ArrayList<>(polygon.size());
        for (Point p : polygon) {
            out.add(toOriginal(p.x(), p.y()));
        }
        return out;
    }

    /** 轴对齐外接矩形，供只认 bboxX/Y/W/H 的老页面使用；新页面应读四点 */
    public int[] toOriginalBox(List<Point> polygon) {
        List<Point> mapped = toOriginal(polygon);
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (Point p : mapped) {
            minX = Math.min(minX, p.x());
            minY = Math.min(minY, p.y());
            maxX = Math.max(maxX, p.x());
            maxY = Math.max(maxY, p.y());
        }
        int x = (int) Math.floor(minX);
        int y = (int) Math.floor(minY);
        int w = Math.max(1, (int) Math.ceil(maxX - minX));
        int h = Math.max(1, (int) Math.ceil(maxY - minY));
        return new int[]{x, y, w, h};
    }

    /** 3×3 逆矩阵；退化矩阵返回单位阵，让调用方落到“未矫正”而不是抛异常 */
    static double[] invert(double[] m) {
        double det = m[0] * (m[4] * m[8] - m[5] * m[7])
                - m[1] * (m[3] * m[8] - m[5] * m[6])
                + m[2] * (m[3] * m[7] - m[4] * m[6]);
        if (Math.abs(det) < 1e-12) {
            return new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
        }
        double invDet = 1.0 / det;
        return new double[]{
                (m[4] * m[8] - m[5] * m[7]) * invDet,
                (m[2] * m[7] - m[1] * m[8]) * invDet,
                (m[1] * m[5] - m[2] * m[4]) * invDet,
                (m[5] * m[6] - m[3] * m[8]) * invDet,
                (m[0] * m[8] - m[2] * m[6]) * invDet,
                (m[2] * m[3] - m[0] * m[5]) * invDet,
                (m[3] * m[7] - m[4] * m[6]) * invDet,
                (m[1] * m[6] - m[0] * m[7]) * invDet,
                (m[0] * m[4] - m[1] * m[3]) * invDet
        };
    }

    private static double clamp(double v, int max) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return 0;
        }
        return Math.max(0, Math.min(max, v));
    }
}
