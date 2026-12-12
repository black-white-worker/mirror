package com.biaojing.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 单品与包材台账。第三层一致性的载体：标签与生产、包材一致。
 */
@Data
@TableName("sku_ledger")
public class SkuLedger {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String skuCode;
    private String productName;
    private String packagingVersion;
    private Integer stockQty;
    private LocalDate productionDate;
    private Integer shelfLifeDays;
    private String channel;
    private Integer priority;
    private String planAction;
    private LocalDateTime createdAt;
}
