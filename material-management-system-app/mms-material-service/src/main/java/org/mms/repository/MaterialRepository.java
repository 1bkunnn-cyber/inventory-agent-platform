package org.mms.repository;

import org.mms.pojo.entity.Material;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MaterialRepository extends JpaRepository<Material, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<Material> findLockedById(Long id);

    boolean existsByMaterialNumber(String materialNumber);

    long countByMaterialNumberStartingWith(String prefix);

    boolean existsByMaterialTypeId(Long materialTypeId);

    @Modifying
    @Query("UPDATE Material m SET m.quantity = m.quantity + :qty WHERE m.id = :id AND :qty > 0 AND m.quantity <= 2147483647 - :qty")
    int addStock(@Param("id") Long id, @Param("qty") int qty);

    @Modifying
    @Query("UPDATE Material m SET m.quantity = m.quantity - :qty WHERE m.id = :id AND :qty > 0 AND m.quantity >= :qty")
    int deductStock(@Param("id") Long id, @Param("qty") int qty);
}