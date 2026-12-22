package org.mms.pojo.request;

import lombok.Data;

import java.time.LocalDate;

@Data
public class EmployeeRequest {
    private Long id;
    private String name;
    private String phone;
    private LocalDate createTime;
    private Long departmentId;
}