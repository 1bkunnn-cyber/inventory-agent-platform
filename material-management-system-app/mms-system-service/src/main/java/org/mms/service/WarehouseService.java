package org.mms.service;

import org.mms.pojo.entity.Warehouse;
import org.mms.pojo.request.WarehouseRequest;

import java.util.List;

public interface WarehouseService {
    Warehouse create(WarehouseRequest request);
    Warehouse getById(Long id);
    List<Warehouse> getAll();
    Warehouse update(WarehouseRequest request);
    void delete(Long id);
}