package org.mms.service.impl;

import org.mms.security.CurrentUser;

import org.mms.exception.BusinessException;
import org.mms.pojo.dto.VehicleDto;
import org.mms.pojo.entity.Vehicle;
import org.mms.pojo.request.VehicleRequest;
import org.mms.repository.VehicleRepository;
import org.mms.service.VehicleService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

@Service
public class VehicleServiceImpl implements VehicleService {
    @Autowired
    private CurrentUser actor;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Override
    public List<Vehicle> list() {
        actor.check(actor.has("/vehicle-manage") || actor.has("/transportation-manage"));
        return vehicleRepository.findAll();
    }

    @Override
    public Vehicle getById(Long id) {
        actor.check(actor.has("/vehicle-manage") || actor.has("/transportation-manage"));
        return vehicleRepository.findById(id)
                .orElseThrow(() -> new BusinessException("车辆不存在"));
    }

    @Override
    public Vehicle create(VehicleRequest request) {
        actor.require("/vehicle-manage");
        if (vehicleRepository.existsByLicensePlate(request.getLicensePlate())) {
            throw new BusinessException("车牌号 " + request.getLicensePlate() + " 已存在，请重新输入");
        }
        Vehicle entity = new Vehicle();
        BeanUtils.copyProperties(request, entity, "id", "status", "currentTransportationId", "createTime");
        entity.setStatus(Vehicle.STATUS_MAINTENANCE.equals(request.getStatus())
                ? Vehicle.STATUS_MAINTENANCE : Vehicle.STATUS_AVAILABLE);
        return vehicleRepository.save(entity);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public Vehicle update(VehicleRequest request) {
        actor.require("/vehicle-manage");
        Vehicle entity = vehicleRepository.findLockedById(request.getId())
                .orElseThrow(() -> new BusinessException("车辆不存在"));
        // 编辑时：排除自身后检查车牌号是否被占用
        if (vehicleRepository.existsByLicensePlateAndIdNot(request.getLicensePlate(), request.getId())) {
            throw new BusinessException("车牌号 " + request.getLicensePlate() + " 已存在，请重新输入");
        }
        BeanUtils.copyProperties(request, entity, "id", "status", "currentTransportationId", "createTime");
        return vehicleRepository.save(entity);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void delete(Long id) {
        actor.require("/vehicle-manage");
        Vehicle vehicle = vehicleRepository.findLockedById(id)
                .orElseThrow(() -> new BusinessException("车辆不存在"));
        if (Objects.equals(vehicle.getStatus(), Vehicle.STATUS_IN_USE)) {
            throw new BusinessException("车辆 '" + vehicle.getLicensePlate() + "' 当前状态为'使用中'，存在关联的运输任务，无法删除");
        }
        vehicleRepository.deleteById(id);
    }
}