package com.biaojing.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("label")
public class Label {

    @TableId(type = IdType.AUTO)
    private Long id;
    /** 归属账号；历史种子数据由启动迁移回填到默认管理员 */
    private Long ownerId;
    private String labelNo;
    private String productName;
    private String category;
    private String skuCode;
    private String netContent;
    private String imageKey;
    private String rawText;
    private String source;
    private String status;
    private LocalDate productionDate;
    private Integer shelfLifeDays;
    private LocalDateTime createdAt;
}
