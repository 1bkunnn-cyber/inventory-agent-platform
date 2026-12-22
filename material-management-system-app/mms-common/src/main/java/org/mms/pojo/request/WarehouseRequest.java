package org.mms.pojo.request;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class WarehouseRequest {
    private Long id;
    private String name;
    private LocalDateTime createTime;
}
