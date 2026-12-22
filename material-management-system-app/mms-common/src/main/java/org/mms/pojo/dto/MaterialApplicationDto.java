package org.mms.pojo.dto;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class MaterialApplicationDto {
    private Long id;
    private Long materialId;
    private String materialName; // 物资名称
    private int quantity;
    private String applyReason; // 申请原因
    private String status; // 状态
    private String urgency; // 紧急程度: 普通/紧急
    private Long applicantId;
    private String applicantName; // 申请人姓名
    private Long reviewerId;
    private String reviewerName; // 审核人姓名
    private String reviewComments; // 审核意见
    private LocalDateTime createTime;
    private LocalDateTime reviewTime;
}