package org.mms.pojo.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class MaterialTypeDto {
    private Long id;
    private String typeNumber;
    private String name;
    private String description;
    private LocalDateTime createTime;
}