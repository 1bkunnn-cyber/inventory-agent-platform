package org.mms.pojo.request;

import lombok.Data;

@Data
public class MaterialApplicationUpdateRequest {
    private Long id;                // 要修改的申请 ID
    private Long materialId;        // 修改后的物资 ID
    private int quantity;           // 修改后的数量
    private String applyReason;     // 修改后的申请原因 (可选)
    private String urgency;         // 修改后的紧急程度 (可选)
    // 只能修改 "待审核" 状态的申请
}