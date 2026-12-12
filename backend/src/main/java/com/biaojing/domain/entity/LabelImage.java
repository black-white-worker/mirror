package com.biaojing.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 图片层：一张上传照片的完整处理档案。
 *
 * <p>原图与矫正图分列存 key；变换对象（缩放、透视矩阵、裁剪偏移、压缩系数）
 * 是坐标反算的唯一依据，必须随图落库，不能只留在内存。</p>
 */
@Data
@TableName("label_image")
public class LabelImage {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long labelId;
    /** 原图存储 key，证据源头，永不覆盖 */
    private String originalKey;
    /** 送 OCR 的最终图 key（矫正+压缩后） */
    private String processedKey;
    /** 矫正后的图 key，未矫正时与 processedKey 相同 */
    private String rectifiedKey;

    private Integer originalWidth;
    private Integer originalHeight;
    private Integer processedWidth;
    private Integer processedHeight;

    /** 原图到处理图的等比缩放比例 */
    private BigDecimal scale;
    /** 3×3 透视矩阵，行主序 JSON 数组 */
    private String matrixJson;
    private BigDecimal cropX;
    private BigDecimal cropY;
    /** 裁剪图到送 OCR 图的压缩比例 k */
    private BigDecimal compressRatio;

    /** 1 已矫正 / 0 未矫正（降级） */
    private Integer rectified;
    private String degradeReason;

    /** 质量结论 JSON（blur/glare/dark/tilt/passed/advice） */
    private String qualityJson;
    private String qualityAdvice;

    /** 拍摄条件备注，人工填写，便于复盘 */
    private String captureNote;
    /** 各阶段耗时 JSON，性能指标的原始数据 */
    private String stageMsJson;
    /** 端到端总耗时（毫秒），P50/P95 的原始数据 */
    private Long totalMs;
    /** 数据来源：CLOUD / LOCAL / PRESET / NONE */
    private String dataSource;
    /** 原始层请求 ID，便于对账 */
    private String ocrRequestId;

    private LocalDateTime createdAt;
}
