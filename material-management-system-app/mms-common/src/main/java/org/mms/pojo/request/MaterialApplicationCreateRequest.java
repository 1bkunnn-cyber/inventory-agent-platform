package org.mms.pojo.request;

import lombok.Data;

@Data
public class MaterialApplicationCreateRequest {
    private Long materialId;        // 申请的物资 ID
    private int quantity;           // 申请数量
    private Long applicantId;       // 申请人 ID
    private String applyReason;     // 申请原因 (可选)
    private String urgency;         // 紧急程度: 普通/紧急 (默认普通)
}