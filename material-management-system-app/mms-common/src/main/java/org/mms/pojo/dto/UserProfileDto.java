package org.mms.pojo.dto;

import lombok.Data;

@Data
public class UserProfileDto {
    private Long id;
    private String username;
    private String position;
    private String role;
    private String employeeName;
    private String employeePhone;
    private String departmentName;
    private Long employeeId;
}