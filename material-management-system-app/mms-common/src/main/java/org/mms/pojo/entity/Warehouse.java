package org.mms.pojo.entity;

import lombok.Data;
import jakarta.persistence.*;
import org.mms.pojo.dto.WarehouseDto;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "warehouses")
public class Warehouse {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private LocalDateTime createTime;

    @PrePersist
    protected void onCreate() {
        createTime = LocalDateTime.now();
    }

    public WarehouseDto convert() {
        WarehouseDto warehouseDto = new WarehouseDto();
        warehouseDto.setId(id);
        warehouseDto.setName(name);
        warehouseDto.setCreateTime(createTime);
        return warehouseDto;
    }
}