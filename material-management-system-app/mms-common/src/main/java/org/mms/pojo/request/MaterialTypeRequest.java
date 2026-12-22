package org.mms.pojo.request;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class MaterialTypeRequest {
    private Long id;
    private String typeNumber;
    private String name;
    private String description;
    private LocalDateTime createTime;
}