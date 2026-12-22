package org.mms.pojo.entity;

import lombok.Data;
import jakarta.persistence.*;
import org.mms.pojo.dto.MaterialOutboundDto;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "stock_outs")
public class MaterialOutbound {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "application_id")
    private Long applicationId;
    private String outboundNumber;
    @ManyToOne
    @JoinColumn(name = "material_id")
    private Material material;
    private int quantity;
    @ManyToOne
    @JoinColumn(name = "operator_id")
    private User operator;
    @ManyToOne
    @JoinColumn(name = "reviewer_id")
    private User reviewer;
    private String status;
    private LocalDateTime outboundTime;

    @PrePersist
    protected void onCreate() {
        outboundTime = LocalDateTime.now();
    }

    public MaterialOutboundDto convert() {
        MaterialOutboundDto materialOutboundDto = new MaterialOutboundDto();
        materialOutboundDto.setId(id);
        materialOutboundDto.setApplicationId(applicationId);
        materialOutboundDto.setOutboundNumber(outboundNumber);
        materialOutboundDto.setMaterialId(material.getId());
        materialOutboundDto.setQuantity(quantity);
        materialOutboundDto.setOperatorId(operator.getId());
        materialOutboundDto.setReviewerId(reviewer != null ? reviewer.getId() : null);
        materialOutboundDto.setStatus(status);
        materialOutboundDto.setOutboundTime(outboundTime);
        return materialOutboundDto;
    }
}
