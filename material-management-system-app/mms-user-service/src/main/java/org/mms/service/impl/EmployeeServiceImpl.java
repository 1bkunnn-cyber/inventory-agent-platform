package org.mms.service.impl;

import org.mms.security.CurrentUser;

import org.mms.exception.BusinessException;
import org.mms.pojo.dto.UserProfileDto;
import org.mms.pojo.entity.Department;
import org.mms.pojo.entity.Employee;
import org.mms.pojo.entity.User;
import org.mms.pojo.request.EmployeeRequest;
import org.mms.repository.DepartmentRepository;
import org.mms.repository.EmployeeRepository;
import org.mms.repository.UserRepository;
import org.mms.service.EmployeeService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class EmployeeServiceImpl implements EmployeeService {
    @Autowired
    private CurrentUser actor;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private DepartmentRepository departmentRepository;

    @Autowired
    private UserRepository userRepository;

    @Override
    public List<Employee> list() {
        actor.require("/employee-manage");
        return employeeRepository.findAll();
    }

    @Override
    public Employee getById(Long id) {
        actor.require("/employee-manage");
        return employeeRepository.findById(id)
                .orElseThrow(() -> new BusinessException("员工不存在"));
    }

    @Override
    public Employee create(EmployeeRequest request) {
        actor.require("/employee-manage");
        Employee entity = new Employee();
        BeanUtils.copyProperties(request, entity);
        Department department = departmentRepository.findById(request.getDepartmentId())
                .orElseThrow(() -> new BusinessException("部门不存在"));
        entity.setDepartment(department);
        return employeeRepository.save(entity);
    }

    @Override
    public Employee update(EmployeeRequest request) {
        actor.require("/employee-manage");
        Employee entity = employeeRepository.findById(request.getId())
                .orElseThrow(() -> new BusinessException("员工不存在"));
        BeanUtils.copyProperties(request, entity);
        Department department = departmentRepository.findById(request.getDepartmentId())
                .orElseThrow(() -> new BusinessException("部门不存在"));
        entity.setDepartment(department);
        return employeeRepository.save(entity);
    }

    @Override
    public void delete(Long id) {
        actor.require("/employee-manage");
        employeeRepository.deleteById(id);
    }

    @Override
    @Transactional
    public Employee bindUser(Long employeeId, Long userId) {
        actor.require("/employee-manage");
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new BusinessException("员工不存在"));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException("用户不存在"));
        Employee existing = employeeRepository.findByUserId(userId);
        if (existing != null && !existing.getId().equals(employeeId)) {
            throw new BusinessException("该用户已绑定其他员工，请先解绑");
        }
        if (employee.getUser() != null && employee.getUser().getId().equals(userId)) {
            throw new BusinessException("该员工已绑定此用户");
        }
        employee.setUser(user);
        return employeeRepository.save(employee);
    }

    @Override
    @Transactional
    public Employee unbindUser(Long employeeId) {
        actor.require("/employee-manage");
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new BusinessException("员工不存在"));
        if (employee.getUser() == null) {
            throw new BusinessException("该员工未绑定任何用户");
        }
        employee.setUser(null);
        return employeeRepository.save(employee);
    }

    @Override
    public Employee getByUserId(Long userId) {
        actor.check(actor.id().equals(userId) || actor.has("/employee-manage"));
        return employeeRepository.findByUserId(userId);
    }

    @Override
    public UserProfileDto getUserProfile(Long userId) {
        actor.check(actor.id().equals(userId) || actor.has("/employee-manage"));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException("用户不存在"));
        UserProfileDto profile = new UserProfileDto();
        profile.setId(user.getId());
        profile.setUsername(user.getUsername());
        profile.setPosition(user.getPosition());
        profile.setRole(user.getRole());
        Employee employee = employeeRepository.findByUserId(userId);
        if (employee != null) {
            profile.setEmployeeId(employee.getId());
            profile.setEmployeeName(employee.getName());
            profile.setEmployeePhone(employee.getPhone());
            if (employee.getDepartment() != null) {
                profile.setDepartmentName(employee.getDepartment().getName());
            }
        }
        return profile;
    }
}