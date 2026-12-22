package org.mms.pojo.dto;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class WarehouseDto {
    private Long id;
    private String name;
    private LocalDateTime createTime;
}