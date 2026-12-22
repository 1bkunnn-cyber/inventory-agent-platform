package org.mms.service.impl;

import org.mms.security.CurrentUser;

import org.mms.exception.BusinessException;
import org.mms.pojo.dto.DepartmentDto;
import org.mms.pojo.entity.Department;
import org.mms.pojo.request.DepartmentRequest;
import org.mms.repository.DepartmentRepository;
import org.mms.service.DepartmentService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

@Service
public class DepartmentServiceImpl implements DepartmentService {
    @Autowired
    private CurrentUser actor;

    @Autowired
    private org.mms.service.DepartmentCache cache;

    @Autowired
    private DepartmentRepository departmentRepository;

    @Override
    public List<DepartmentDto> list() {
        actor.id();
        return cache.read(this::load);
    }

    private List<DepartmentDto> load() {
        return departmentRepository.findAll().stream().map(entity -> {
            DepartmentDto dto = new DepartmentDto();
            BeanUtils.copyProperties(entity, dto);
            return dto;
        }).collect(Collectors.toList());
    }

    @Override
    public DepartmentDto getById(Long id) {
        return list().stream().filter(dto -> dto.getId().equals(id)).findFirst()
                .orElseThrow(() -> new BusinessException("部门不存在"));
    }

    @Override
    public void create(DepartmentRequest request) {
        actor.require("/department-manage");
        if (departmentRepository.existsByName(request.getName())) {
            throw new BusinessException("部门名称已存在");
        }
        Department entity = new Department();
        BeanUtils.copyProperties(request, entity);
        departmentRepository.save(entity);
        cache.invalidate();
    }

    @Override
    public void update(DepartmentRequest request) {
        actor.require("/department-manage");
        Department entity = departmentRepository.findById(request.getId())
                .orElseThrow(() -> new BusinessException("部门不存在"));
        if (!entity.getName().equals(request.getName())
                && departmentRepository.existsByName(request.getName())) {
            throw new BusinessException("部门名称已存在");
        }
        BeanUtils.copyProperties(request, entity);
        departmentRepository.save(entity);
        cache.invalidate();
    }

    @Override
    public void delete(Long id) {
        actor.require("/department-manage");
        departmentRepository.deleteById(id);
        cache.invalidate();
    }
}