package org.mms.pojo.entity;

import lombok.Data;
import jakarta.persistence.*;
import org.mms.pojo.dto.MaterialInboundDto;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "stock_ins")
public class MaterialInbound {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String inboundNumber;
    @ManyToOne
    @JoinColumn(name = "material_id")
    private Material material;
    private int quantity;
    private String status;
    @ManyToOne
    @JoinColumn(name = "reviewer_id")
    private User reviewer;
    @ManyToOne
    @JoinColumn(name = "operator_id")
    private User operator;
    private LocalDateTime inboundTime;
    private LocalDate expirationDate;

    @PrePersist
    protected void onCreate() {
        this.inboundTime = LocalDateTime.now();
    }

    public MaterialInboundDto convert() {
        MaterialInboundDto materialInboundDto = new MaterialInboundDto();
        materialInboundDto.setId(id);
        materialInboundDto.setInboundNumber(inboundNumber);
        materialInboundDto.setMaterialId(material.getId());
        materialInboundDto.setQuantity(quantity);
        materialInboundDto.setStatus(status);
        materialInboundDto.setReviewerId(reviewer != null ? reviewer.getId() : null);
        materialInboundDto.setOperatorId(operator != null ? operator.getId() : null);
        materialInboundDto.setInboundTime(inboundTime);
        materialInboundDto.setExpirationDate(expirationDate);
        return materialInboundDto;
    }
}
