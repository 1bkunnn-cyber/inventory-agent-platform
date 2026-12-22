package org.mms.service;

import org.mms.pojo.entity.MaterialInbound;
import org.mms.pojo.request.MaterialInboundRequest;
import org.mms.pojo.request.MaterialInboundReviewRequest;

import java.util.List;

public interface InboundService {
    List<MaterialInbound> list();
    MaterialInbound getById(Long id);
    MaterialInbound create(MaterialInboundRequest request, Long actorId);
    MaterialInbound update(MaterialInboundRequest request, Long actorId);
    MaterialInbound review(MaterialInboundReviewRequest request, Long reviewerId);
    void delete(Long id, Long actorId);
    String getNextCandidateNumber();
}
