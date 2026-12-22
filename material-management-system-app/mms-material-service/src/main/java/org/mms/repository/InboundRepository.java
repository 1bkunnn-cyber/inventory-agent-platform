package org.mms.repository;

import org.mms.pojo.entity.MaterialInbound;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InboundRepository extends JpaRepository<MaterialInbound, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<MaterialInbound> findLockedById(Long id);

    boolean existsByInboundNumber(String inboundNumber);

    /** 统计指定前缀的入库编号数量（用于生成候选编号） */
    long countByInboundNumberStartingWith(String prefix);

    /** 删除物资前检查是否存在关联入库记录 */
    boolean existsByMaterialId(Long materialId);
}
