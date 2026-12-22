package org.mms.pojo.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class MaterialDto {
    private Long id;
    private Long typeId;
    private Long warehouseId;
    private String materialNumber;
    private String name;
    private int quantity;
    private boolean lowStock;
    private String status;
    private LocalDateTime createTime;
}