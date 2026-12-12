package com.biaojing.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 标签字段：结构化结果 + 原图坐标 + 置信度。
 * 这三样是“证据定位”成立的前提，缺一样就退化成一段文字。
 */
@Data
@TableName("label_field")
public class LabelField {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long labelId;
    private String fieldKey;
    private String fieldLabel;
    private String fieldValue;
    private String unit;
    private BigDecimal numericValue;
    private BigDecimal confidence;
    private Integer bboxX;
    private Integer bboxY;
    private Integer bboxW;
    private Integer bboxH;
    private Integer imagePage;
    private Integer manualCorrected;

    /** 图片层主键：同一标签可能有多张图，字段必须能指回它所属的原图 */
    private Long imageId;
    /** 命中的原始文本片段，保留给人工核对与指标统计 */
    private String rawText;
    /** AUTO / MANUAL：人工改过的字段不能混进自动识别准确率 */
    private String source;
    /** 识别引擎标识：cloud / local:http / preset / manual */
    private String engine;
    /** 原图坐标系四点框 JSON：[[x,y],[x,y],[x,y],[x,y]] */
    private String bboxJson;

    private LocalDateTime createdAt;
}
