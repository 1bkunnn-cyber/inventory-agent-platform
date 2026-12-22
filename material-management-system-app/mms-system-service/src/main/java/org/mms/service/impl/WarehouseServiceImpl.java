package org.mms.service.impl;

import org.mms.security.CurrentUser;

import org.mms.pojo.entity.Warehouse;
import org.mms.pojo.request.WarehouseRequest;
import org.mms.repository.WarehouseRepository;
import org.mms.service.WarehouseService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class WarehouseServiceImpl implements WarehouseService {
    @org.springframework.beans.factory.annotation.Autowired
    private CurrentUser actor;

    private final WarehouseRepository warehouseRepository;

    public WarehouseServiceImpl(WarehouseRepository warehouseRepository) {
        this.warehouseRepository = warehouseRepository;
    }

    @Override
    public Warehouse create(WarehouseRequest request) {
        actor.require("/warehouse-manage");
        Warehouse warehouse = new Warehouse();
        warehouse.setName(request.getName());
        return warehouseRepository.save(warehouse);
    }

    @Override
    public Warehouse getById(Long id) {
        actor.id();
        return warehouseRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Warehouse not found with id: " + id));
    }

    @Override
    public List<Warehouse> getAll() {
        actor.id();
        return warehouseRepository.findAll();
    }

    @Override
    public Warehouse update(WarehouseRequest request) {
        actor.require("/warehouse-manage");
        Warehouse warehouse = warehouseRepository.findById(request.getId())
                .orElseThrow(() -> new RuntimeException("Warehouse not found with id: " + request.getId()));
        warehouse.setName(request.getName());
        return warehouseRepository.save(warehouse);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        actor.require("/warehouse-manage");
        Warehouse warehouse = warehouseRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("仓库不存在"));

        long materialCount = warehouseRepository.countMaterialsByWarehouseId(id);
        if (materialCount > 0) {
            throw new RuntimeException("该仓库中还存在物资，请先转移或删除物资后再删除仓库");
        }

        warehouseRepository.deleteById(id);
    }
}