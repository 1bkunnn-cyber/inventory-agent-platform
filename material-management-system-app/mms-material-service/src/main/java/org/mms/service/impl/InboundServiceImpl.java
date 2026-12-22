package org.mms.service.impl;

import org.mms.exception.BusinessException;
import org.mms.pojo.entity.Material;
import org.mms.pojo.entity.MaterialInbound;
import org.mms.pojo.entity.User;
import org.mms.pojo.request.MaterialInboundRequest;
import org.mms.pojo.request.MaterialInboundReviewRequest;
import org.mms.repository.MaterialRepository;
import org.mms.repository.InboundRepository;
import org.mms.repository.UserLookup;
import org.mms.service.InboundService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional
public class InboundServiceImpl implements InboundService {
    @Autowired
    private StockLedger ledger;
    @Autowired
    private InboundRepository inboundRepository;
    @Autowired
    private MaterialRepository materialRepository;
    @Autowired
    private UserLookup userRepository;

    @Override
    public List<MaterialInbound> list() {
        return inboundRepository.findAll();
    }

    @Override
    public MaterialInbound getById(Long id) {
        return inboundRepository.findById(id)
                .orElseThrow(() -> new BusinessException("入库记录不存在"));
    }

    @Override
    public MaterialInbound create(MaterialInboundRequest request, Long actorId) {
        StockLedger.requirePositive(request.getQuantity());
        Material material = materialRepository.findById(request.getMaterialId())
                .orElseThrow(() -> new BusinessException("物资不存在"));
        User operator = userRepository.findById(actorId)
                .orElseThrow(() -> new BusinessException("操作员不存在"));

        MaterialInbound entity = new MaterialInbound();
        entity.setInboundNumber(StockLedger.number("IN"));
        entity.setMaterial(material);
        entity.setQuantity(request.getQuantity());
        entity.setStatus("待审核");
        entity.setOperator(operator);
        entity.setReviewer(null);
        entity.setExpirationDate(request.getExpirationDate());

        return inboundRepository.save(entity);
    }

    @Override
    public MaterialInbound update(MaterialInboundRequest request, Long actorId) {
        StockLedger.requirePositive(request.getQuantity());
        MaterialInbound inbound = inboundRepository.findLockedById(request.getId())
                .orElseThrow(() -> new BusinessException("入库记录不存在"));
        if (!inbound.getOperator().getId().equals(actorId)) {
            throw new BusinessException("仅提交人可以修改或删除单据");
        }
        if (!isPendingStatus(inbound.getStatus())) {
            throw new BusinessException("只能编辑待审核状态的记录");
        }
        Material material = materialRepository.findById(request.getMaterialId())
                .orElseThrow(() -> new BusinessException("物资不存在"));
        User operator = userRepository.findById(actorId)
                .orElseThrow(() -> new BusinessException("操作员不存在"));

        inbound.setMaterial(material);
        inbound.setQuantity(request.getQuantity());
        inbound.setOperator(operator);
        inbound.setExpirationDate(request.getExpirationDate());

        return inboundRepository.save(inbound);
    }

    @Override
    public MaterialInbound review(MaterialInboundReviewRequest request, Long reviewerId) {
        MaterialInbound entity = inboundRepository.findLockedById(request.getId())
                .orElseThrow(() -> new BusinessException("入库记录不存在"));
        if (entity.getReviewer() != null && entity.getReviewer().getId().equals(reviewerId)
                && entity.getStatus().equals(normalizeReviewStatus(request.getStatus()))) {
            return entity;
        }
        if (!isPendingStatus(entity.getStatus())) {
            throw new BusinessException("只能审核待审核状态的记录");
        }
        User reviewer = userRepository.findById(reviewerId)
                .orElseThrow(() -> new BusinessException("审核人不存在"));

        // 不能自己审核自己提交的记录
        if (entity.getOperator() != null
                && entity.getOperator().getId().equals(reviewerId)) {
            throw new BusinessException("不能审核自己提交的入库记录，请由其他人员审核");
        }

        String normalizedStatus = normalizeReviewStatus(request.getStatus());
        if (normalizedStatus == null) {
            throw new BusinessException("无效的审核状态，只能是 '通过' 或 '拒绝'");
        }
        entity.setStatus(normalizedStatus);
        entity.setReviewer(reviewer);
        if ("通过".equals(normalizedStatus)) {
            ledger.receive(entity, reviewerId);
        }

        return inboundRepository.save(entity);
    }

    private boolean isPendingStatus(String status) {
        return "待审核".equals(status) || "PENDING".equalsIgnoreCase(status);
    }

    private String normalizeReviewStatus(String status) {
        if (status == null) {
            return null;
        }
        if ("通过".equals(status) || "APPROVED".equalsIgnoreCase(status)) {
            return "通过";
        }
        if ("拒绝".equals(status) || "未通过".equals(status) || "REJECTED".equalsIgnoreCase(status)) {
            return "拒绝";
        }
        return null;
    }

    @Override
    public void delete(Long id, Long actorId) {
        MaterialInbound inbound = inboundRepository.findLockedById(id)
                .orElseThrow(() -> new BusinessException("入库记录不存在"));
        if (!inbound.getOperator().getId().equals(actorId)) {
            throw new BusinessException("仅提交人可以修改或删除单据");
        }
        if (!"待审核".equals(inbound.getStatus())) {
            throw new BusinessException("只能删除待审核状态的记录");
        }
        inboundRepository.deleteById(id);
    }

    @Override
    public String getNextCandidateNumber() {
        return StockLedger.number("IN");
    }
}

