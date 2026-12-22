package org.mms.repository;

import org.mms.pojo.entity.Warehouse;
import org.springframework.data.repository.Repository;
import java.util.Optional;

public interface WarehouseLookup extends Repository<Warehouse, Long> {
    Optional<Warehouse> findById(Long id);
}
