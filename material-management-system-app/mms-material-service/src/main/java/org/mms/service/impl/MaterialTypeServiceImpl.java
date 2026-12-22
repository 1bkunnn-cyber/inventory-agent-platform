package org.mms.service.impl;

import org.mms.exception.BusinessException;
import org.mms.pojo.dto.MaterialTypeDto;
import org.mms.pojo.entity.MaterialType;
import org.mms.pojo.request.MaterialTypeRequest;
import org.mms.repository.MaterialRepository;
import org.mms.repository.MaterialTypeRepository;
import org.mms.service.MaterialTypeService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class MaterialTypeServiceImpl implements MaterialTypeService {
    @Autowired
    private MaterialTypeRepository materialTypeRepository;

    @Autowired
    private MaterialRepository materialRepository;

    @Override
    public List<MaterialType> list() {
        return materialTypeRepository.findAll();
    }

    @Override
    public MaterialType getById(Long id) {
         return materialTypeRepository.findById(id)
                .orElseThrow(() -> new BusinessException("物资类型不存在"));
    }

    @Override
    public MaterialType create(MaterialTypeRequest request) {
        // 校验编号唯一性
        if (materialTypeRepository.existsByTypeNumber(request.getTypeNumber())) {
            throw new BusinessException("类型编号 " + request.getTypeNumber() + " 已存在，请重新生成");
        }
        MaterialType entity = new MaterialType();
        BeanUtils.copyProperties(request, entity);
        return materialTypeRepository.save(entity);
    }

    @Override
    public MaterialType update(MaterialTypeRequest request) {
        MaterialType entity = materialTypeRepository.findById(request.getId())
                .orElseThrow(() -> new BusinessException("物资类型不存在"));
        BeanUtils.copyProperties(request, entity);
        return materialTypeRepository.save(entity);
    }

    @Override
    public void delete(Long id) {
        // 删除前检查是否存在关联物资
        if (materialRepository.existsByMaterialTypeId(id)) {
            throw new BusinessException("该类型下存在关联物资，无法删除");
        }
        materialTypeRepository.deleteById(id);
    }
}