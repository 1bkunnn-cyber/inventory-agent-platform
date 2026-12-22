package org.mms.pojo.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class EmployeeDto {
    private Long id;
    private String name;
    private String phone;
    private LocalDateTime createTime;
    private Long departmentId;
    private String departmentName;
    private Long userId;
    private String username;
    private String position;
}