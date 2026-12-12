package com.biaojing.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 条款库。规则表只存"怎么判"，条款表存"依据是什么"，
 * 报告页点条款号能展开要点，答辩时才说得清每条结论从哪来。
 */
@Data
@TableName("clause")
public class Clause {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String standardCode;
    private String standardVersion;
    private String clauseNo;
    /** 要点摘录，不是标准原文；正式引用以标准正式文本为准 */
    private String clauseText;
    private String scope;
    private String sourceUrl;
    private LocalDateTime createdAt;
}
