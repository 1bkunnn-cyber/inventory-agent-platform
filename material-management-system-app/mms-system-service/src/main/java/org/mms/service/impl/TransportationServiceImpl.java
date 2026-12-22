package org.mms.service.impl;

import org.mms.security.CurrentUser;

import org.mms.exception.BusinessException;
import org.mms.pojo.entity.Transportation;
import org.mms.pojo.entity.Vehicle;
import org.mms.pojo.request.TransportationRequest;
import org.mms.repository.TransportationRepository;
import org.mms.repository.VehicleRepository;
import org.mms.service.TransportationService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
public class TransportationServiceImpl implements TransportationService {
    @Autowired
    private CurrentUser actor;

    @Autowired
    private TransportationRepository transportationRepository;
    @Autowired
    private VehicleRepository vehicleRepository;

    @Override
    public List<Transportation> list() {
        actor.require("/transportation-manage");
        return transportationRepository.findAll();
    }

    @Override
    public Transportation getById(Long id) {
        actor.require("/transportation-manage");
        return transportationRepository.findById(id)
                .orElseThrow(() -> new BusinessException("运输记录不存在 (ID: " + id + ")"));
    }

    @Override
    @Transactional // 保证原子性操作
    public Transportation create(TransportationRequest request) {
        actor.require("/transportation-manage");
        if (request.getVehicleId() == null) {
            throw new BusinessException("必须选择车辆");
        }
        Vehicle vehicle = vehicleRepository.findLockedById(request.getVehicleId())
                .orElseThrow(() -> new BusinessException("选择的车辆不存在 (ID: " + request.getVehicleId() + ")"));

        if (!vehicle.isAvailable() || vehicle.getCurrentTransportationId() != null) {
            throw new BusinessException("车辆 '" + vehicle.getLicensePlate() + "' 当前状态为 '" + vehicle.getStatus() + "', 不可用");
        }

        Transportation entity = new Transportation();
        BeanUtils.copyProperties(request, entity, "id");
        entity.setVehicle(vehicle);
        if (request.getExpectedMinutes() != null && request.getExpectedMinutes() > 0) {
            if (request.getExpectedMinutes() > 10080) {
                throw new BusinessException("预计到达时间不能超过7天（10080分钟）");
            }
            entity.setExpectedFinishTime(LocalDateTime.now().plusMinutes(request.getExpectedMinutes()));
        }

        vehicle.setStatus(Vehicle.STATUS_IN_USE);
        Transportation saved = transportationRepository.save(entity);
        vehicle.setCurrentTransportationId(saved.getId());
        return saved;
    }

    @Override
    @Transactional // 保证原子性操作
    public Transportation update(TransportationRequest request) {
        actor.require("/transportation-manage");
        if (request.getId() == null) {
            throw new BusinessException("更新运输记录必须提供ID");
        }
        if (request.getVehicleId() == null) {
            throw new BusinessException("必须选择车辆");
        }

        Transportation entity = transportationRepository.findLockedById(request.getId())
                .orElseThrow(() -> new BusinessException("运输记录不存在 (ID: " + request.getId() + ")"));

        if (entity.isCompleted()) throw new BusinessException("已完成运输不能修改");
        Long oldId = entity.getVehicle().getId();
        Long newId = request.getVehicleId();
        Vehicle first = lockVehicle(Math.min(oldId, newId));
        Vehicle second = oldId.equals(newId) ? first : lockVehicle(Math.max(oldId, newId));
        Vehicle oldVehicle = oldId.equals(first.getId()) ? first : second;
        Vehicle newVehicle = newId.equals(first.getId()) ? first : second;
        if (!entity.getId().equals(oldVehicle.getCurrentTransportationId())) {
            throw new BusinessException("车辆已不属于此任务");
        }

        boolean vehicleChanged = !Objects.equals(oldVehicle.getId(), newVehicle.getId());
        if (vehicleChanged && (!newVehicle.isAvailable() || newVehicle.getCurrentTransportationId() != null)) {
            throw new BusinessException("新选择的车辆 '" + newVehicle.getLicensePlate() + "' 当前状态为 '" + newVehicle.getStatus() + "', 不可用");
        }

        entity.setDestination(request.getDestination());
        entity.setVehicle(newVehicle);
        if (request.getExpectedMinutes() != null && request.getExpectedMinutes() > 0) {
            if (request.getExpectedMinutes() > 10080) {
                throw new BusinessException("预计到达时间不能超过7天（10080分钟）");
            }
            entity.setExpectedFinishTime(LocalDateTime.now().plusMinutes(request.getExpectedMinutes()));
        } else {
            entity.setExpectedFinishTime(null);
        }

        if (vehicleChanged) {
            oldVehicle.setStatus(Vehicle.STATUS_AVAILABLE);
            oldVehicle.setCurrentTransportationId(null);

            newVehicle.setStatus(Vehicle.STATUS_IN_USE);
            newVehicle.setCurrentTransportationId(entity.getId());
        }
        return transportationRepository.save(entity);
    }

    @Override
    @Transactional // 保证原子性操作
    public void delete(Long id) {
        actor.require("/transportation-manage");
        Transportation entity = transportationRepository.findLockedById(id)
                .orElseThrow(() -> new BusinessException("运输记录不存在 (ID: " + id + ")"));

        if (!entity.isCompleted()) {
            Vehicle vehicle = lockVehicle(entity.getVehicle().getId());
            if (id.equals(vehicle.getCurrentTransportationId())) {
                vehicle.setCurrentTransportationId(null);
                vehicle.setStatus(Vehicle.STATUS_AVAILABLE);
            }
        }
        transportationRepository.delete(entity);
    }

    private Vehicle lockVehicle(Long id) {
        return vehicleRepository.findLockedById(id)
                .orElseThrow(() -> new BusinessException("车辆不存在"));
    }
}
