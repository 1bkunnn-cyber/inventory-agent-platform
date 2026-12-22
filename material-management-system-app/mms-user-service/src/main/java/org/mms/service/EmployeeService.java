package org.mms.service;

import org.mms.pojo.dto.UserProfileDto;
import org.mms.pojo.entity.Employee;
import org.mms.pojo.request.EmployeeRequest;

import java.util.List;

public interface EmployeeService {
    List<Employee> list();
    Employee getById(Long id);
    Employee create(EmployeeRequest request);
    Employee update(EmployeeRequest request);
    void delete(Long id);
    Employee bindUser(Long employeeId, Long userId);
    Employee unbindUser(Long employeeId);
    Employee getByUserId(Long userId);
    UserProfileDto getUserProfile(Long userId);
}