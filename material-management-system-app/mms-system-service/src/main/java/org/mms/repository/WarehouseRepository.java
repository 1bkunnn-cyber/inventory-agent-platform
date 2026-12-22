package org.mms.repository;

import org.mms.pojo.entity.Warehouse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WarehouseRepository extends JpaRepository<Warehouse, Long> {

    @Query("SELECT COUNT(m) FROM Material m WHERE m.warehouse.id = :warehouseId")
    long countMaterialsByWarehouseId(@Param("warehouseId") Long warehouseId);
}