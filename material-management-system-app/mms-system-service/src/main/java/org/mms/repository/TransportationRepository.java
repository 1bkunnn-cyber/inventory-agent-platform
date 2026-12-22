package org.mms.repository;

import org.mms.pojo.entity.Transportation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;


public interface TransportationRepository extends JpaRepository<Transportation, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<Transportation> findLockedById(Long id);

    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(value = """
            UPDATE transportations t JOIN vehicles v
              ON v.id = t.vehicle_id AND v.current_transportation_id = t.id
            SET t.completed = true, v.current_transportation_id = NULL, v.status = '可用'
            WHERE t.completed = false AND t.expected_finish_time <= :deadline AND v.status = '使用中'
            """, nativeQuery = true)
    int releaseExpired(@org.springframework.data.repository.query.Param("deadline") LocalDateTime deadline);
}
