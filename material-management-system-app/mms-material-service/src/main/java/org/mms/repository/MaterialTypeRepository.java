package org.mms.repository;

import org.mms.pojo.entity.MaterialType;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MaterialTypeRepository extends JpaRepository<MaterialType, Long> {

    /** 校验类型编号是否已存在（唯一性校验） */
    boolean existsByTypeNumber(String typeNumber);
}