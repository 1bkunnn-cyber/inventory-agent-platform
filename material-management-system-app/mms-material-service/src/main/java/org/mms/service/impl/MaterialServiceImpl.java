package org.mms.service.impl;

import org.mms.exception.BusinessException;
import org.mms.pojo.dto.MaterialDto;
import org.mms.pojo.entity.Material;
import org.mms.pojo.entity.MaterialType;
import org.mms.pojo.entity.Warehouse;
import org.mms.pojo.request.MaterialRequest;
import org.mms.repository.InboundRepository;
import org.mms.repository.MaterialRepository;
import org.mms.repository.MaterialTypeRepository;
import org.mms.repository.OutboundRepository;
import org.mms.repository.WarehouseLookup;
import org.mms.service.MaterialService;
import org.springframework.transaction.annotation.Transactional;
import org.mms.repository.MaterialApplicationRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@Transactional
public class MaterialServiceImpl implements MaterialService {
    @Autowired
    private MaterialRepository materialRepository;
    @Autowired
    private MaterialTypeRepository materialTypeRepository;
    @Autowired
    private WarehouseLookup warehouseRepository;
    @Autowired
    private InboundRepository inboundRepository;
    @Autowired
    private OutboundRepository outboundRepository;
    @Autowired
    private MaterialApplicationRepository applicationRepository;

    @Override
    public List<Material> list() {
        return materialRepository.findAll();
    }

    @Override
    public Material getById(Long id) {
        return materialRepository.findById(id)
                .orElseThrow(() -> new BusinessException("物资不存在"));
    }

    @Override
    public Material create(MaterialRequest request) {
        if (materialRepository.existsByMaterialNumber(request.getMaterialNumber())) {
            throw new BusinessException("物资编号 " + request.getMaterialNumber() + " 已存在，请重新输入");
        }
        Material entity = new Material();
        entity.setName(request.getName());
        entity.setMaterialNumber(request.getMaterialNumber());
        entity.setStatus(request.getStatus());
        MaterialType materialType = materialTypeRepository.findById(request.getTypeId())
                .orElseThrow(() -> new BusinessException("物资类型不存在"));
        Warehouse warehouse = warehouseRepository.findById(request.getWarehouseId())
                .orElseThrow(() -> new BusinessException("仓库不存在"));
        entity.setMaterialType(materialType);
        entity.setWarehouse(warehouse);
        return materialRepository.save(entity);
    }

    @Override
    public Material update(MaterialRequest request) {
        Material entity = materialRepository.findLockedById(request.getId())
                .orElseThrow(() -> new BusinessException("物资不存在"));
        if (entity.getQuantity() != 0 && !entity.getWarehouse().getId().equals(request.getWarehouseId())) {
            throw new BusinessException("有库存时不能修改仓库");
        }
        entity.setName(request.getName());
        entity.setMaterialNumber(request.getMaterialNumber());
        entity.setStatus(request.getStatus());
        MaterialType materialType = materialTypeRepository.findById(request.getTypeId())
                .orElseThrow(() -> new BusinessException("物资类型不存在"));
        Warehouse warehouse = warehouseRepository.findById(request.getWarehouseId())
                .orElseThrow(() -> new BusinessException("仓库不存在"));
        entity.setMaterialType(materialType);
        entity.setWarehouse(warehouse);
        return materialRepository.save(entity);
    }

    @Override
    public void delete(Long id) {
        Material material = materialRepository.findLockedById(id)
                .orElseThrow(() -> new BusinessException("物资不存在"));
        if (material.getQuantity() != 0 || applicationRepository.existsByMaterialId(id)) {
            throw new BusinessException("仍有库存或关联申请，无法删除");
        }
        // 删除前检查是否存在关联的入库或出库记录
        if (inboundRepository.existsByMaterialId(id)) {
            throw new BusinessException("该物资存在关联的入库记录，无法删除");
        }
        if (outboundRepository.existsByMaterialId(id)) {
            throw new BusinessException("该物资存在关联的出库记录，无法删除");
        }
        materialRepository.deleteById(id);
    }

    @Override
    public boolean checkNumberUnique(String materialNumber) {
        return !materialRepository.existsByMaterialNumber(materialNumber);
    }

    @Override
    public String getNextCandidateNumber() {
        String prefix = "M";
        long count = materialRepository.countByMaterialNumberStartingWith(prefix);
        int nextSeq = (int) count + 1;
        return prefix + String.format("%03d", nextSeq);
    }
}
