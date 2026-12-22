package org.mms.repository;

import org.mms.pojo.entity.Feedback;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FeedbackRepository extends JpaRepository<Feedback, Long> {
    /** 按提交人查询反馈记录，按时间从新到旧排序 */
    List<Feedback> findBySubmitterIdOrderByCreateTimeDesc(Long submitterId);
}