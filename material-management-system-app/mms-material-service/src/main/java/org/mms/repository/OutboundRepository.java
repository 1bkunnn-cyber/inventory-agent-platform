package org.mms.repository;

import org.mms.pojo.entity.MaterialOutbound;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboundRepository extends JpaRepository<MaterialOutbound, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<MaterialOutbound> findLockedById(Long id);

    boolean existsByApplicationId(Long applicationId);

    /** 校验出库编号是否已存在（唯一性校验） */
    boolean existsByOutboundNumber(String outboundNumber);

    /** 统计指定前缀的出库编号数量（用于生成候选编号） */
    long countByOutboundNumberStartingWith(String prefix);

    /** 删除物资前检查是否存在关联出库记录 */
    boolean existsByMaterialId(Long materialId);
}

