package org.mms.pojo.request;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class DepartmentRequest {
    private Long id;
    private String name;
    private String description;
    private LocalDateTime createTime;
}
