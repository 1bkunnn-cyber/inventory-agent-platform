package org.mms.pojo.entity;

import lombok.Data;
import jakarta.persistence.*;
import org.mms.pojo.dto.MaterialDto;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "materials")
public class Material {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String materialNumber;
    private String name;
    private int quantity;
    private String status;
    @ManyToOne
    @JoinColumn(name = "material_type_id")
    private MaterialType materialType;
    @ManyToOne
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;
    private LocalDateTime createTime;

    @PrePersist
    protected void onCreate() {
        createTime = LocalDateTime.now();
    }

    public MaterialDto convert() {
        MaterialDto materialDto = new MaterialDto();
        materialDto.setId(id);
        materialDto.setMaterialNumber(materialNumber);
        materialDto.setName(name);
        materialDto.setQuantity(quantity);
        materialDto.setLowStock(quantity <= 50);
        materialDto.setStatus(status);
        materialDto.setTypeId(materialType.getId());
        materialDto.setWarehouseId(warehouse.getId());
        materialDto.setCreateTime(createTime);
        return materialDto;
    }
}