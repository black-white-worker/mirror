package com.biaojing.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 核对会话：一次核对动作的不可变快照。
 *
 * <p>为什么不直接查 check_result：重新核对会按“同标签同版本”覆盖旧结果，
 * 历史会话如果依赖 check_result 就会跟着变。这里把行级结果序列化进 payload_json，
 * 之后无论规则怎么改、标签怎么重算，历史会话都能原样复现。</p>
 */
@Data
@TableName("check_session")
public class CheckSession {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long ownerId;
    private String standardVersion;
    private String triggerType;
    private String title;
    private Integer labelCount;
    private Integer issueCount;
    private Integer passed;
    private Integer mismatch;
    private Integer needVerify;
    private Integer insufficient;
    private Integer internalIssues;
    private Integer packagingPending;
    private String payloadJson;
    private LocalDateTime createdAt;
}
