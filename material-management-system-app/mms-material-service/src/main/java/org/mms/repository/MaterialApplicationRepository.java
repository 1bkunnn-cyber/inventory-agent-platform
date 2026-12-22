package org.mms.repository;

import org.mms.pojo.entity.MaterialApplication;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MaterialApplicationRepository extends JpaRepository<MaterialApplication, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<MaterialApplication> findLockedById(Long id);

    boolean existsByMaterialId(Long materialId);
}