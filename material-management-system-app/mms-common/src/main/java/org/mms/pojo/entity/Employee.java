package org.mms.pojo.entity;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import jakarta.persistence.*;
import org.mms.pojo.dto.EmployeeDto;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "employees")
public class Employee {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private String phone;
    private LocalDateTime createTime;

    @ManyToOne
    @JoinColumn(name = "department_id")
    private Department department;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    @JsonIgnoreProperties({"hibernateLazyInitializer", "handler", "password"})
    private User user;

    @PrePersist
    protected void onCreate() {
        createTime = LocalDateTime.now();
    }

    public EmployeeDto convert() {
        EmployeeDto employeeDto = new EmployeeDto();
        employeeDto.setId(id);
        employeeDto.setName(name);
        employeeDto.setPhone(phone);
        employeeDto.setCreateTime(createTime);
        if (department != null) {
            employeeDto.setDepartmentId(department.getId());
            employeeDto.setDepartmentName(department.getName());
        }
        if (user != null) {
            employeeDto.setUserId(user.getId());
            employeeDto.setUsername(user.getUsername());
            employeeDto.setPosition(user.getPosition());
        }
        return employeeDto;
    }
}