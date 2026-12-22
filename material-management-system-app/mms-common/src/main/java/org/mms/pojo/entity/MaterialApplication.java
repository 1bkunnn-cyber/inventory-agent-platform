package org.mms.pojo.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.mms.pojo.dto.MaterialApplicationDto;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "material_applications")
public class MaterialApplication {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY) // 使用 LAZY 获取，提高性能
    @JoinColumn(name = "material_id", nullable = false)
    private Material material; // 申请的物资

    @Column(nullable = false)
    private int quantity; // 申请数量

    @Column(length = 500)
    private String applyReason; // 申请原因 (可选)

    @Column(length = 20, nullable = false)
    private String status;

    @Column(length = 10, nullable = false)
    private String urgency; // 状态: 待审核, 通过, 未通过

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "applicant_id", nullable = false)
    private User applicant; // 申请人 (员工或管理员指定员工)

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewer_id")
    private User reviewer; // 审核人 (管理员或被分配的员工)

    @Column(length = 500)
    private String reviewComments; // 审核意见 (可选)

    @Column(nullable = false)
    private LocalDateTime createTime; // 创建时间

    private LocalDateTime reviewTime; // 审核时间

    @PrePersist
    protected void onCreate() {
        createTime = LocalDateTime.now();
        if (status == null) {
            status = "待审核";
        }
        if (urgency == null) {
            urgency = "普通";
        }
    }

    public MaterialApplicationDto convertToDto() {
        MaterialApplicationDto dto = new MaterialApplicationDto();
        dto.setId(id);
        dto.setMaterialId(material != null ? material.getId() : null);
        dto.setMaterialName(material != null ? material.getName() : null);
        dto.setQuantity(quantity);
        dto.setApplyReason(applyReason);
        dto.setStatus(status);
        dto.setUrgency(urgency);
        dto.setApplicantId(applicant != null ? applicant.getId() : null);
        dto.setApplicantName(applicant != null ? applicant.getPosition() : null);
        dto.setReviewerId(reviewer != null ? reviewer.getId() : null);
        dto.setReviewerName(reviewer != null ? reviewer.getPosition() : null);
        dto.setReviewComments(reviewComments);
        dto.setCreateTime(createTime);
        dto.setReviewTime(reviewTime);
        return dto;
    }
}