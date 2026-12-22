package org.mms.pojo.request;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class MaterialRequest {
    private Long id;
    private Long typeId;
    private Long warehouseId;
    private String materialNumber;
    private String name;
    private int quantity;
    private String status;
    private LocalDateTime createTime;
}