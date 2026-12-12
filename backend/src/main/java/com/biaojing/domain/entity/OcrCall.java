package com.biaojing.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 原始层：每一次识别调用（成功与失败）都留档。
 *
 * <p>失败也要记：答辩时“为什么这条走了预置结果”必须能指着具体一次 429/超时说话，
 * 只留成功记录等于把降级证据删了。</p>
 */
@Data
@TableName("ocr_call")
public class OcrCall {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long labelId;
    private Long imageId;
    /** 引擎标识：cloud / local:http / preset */
    private String provider;
    private String requestId;
    private Integer httpStatus;
    private Long elapsedMs;
    private Integer success;
    private String error;
    /** 厂商完整响应 JSON，不裁剪 */
    private String rawJson;
    /** 图片 SHA-256，用于缓存与实验复盘 */
    private String imageHash;
    private LocalDateTime calledAt;
}
