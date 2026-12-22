// src/main/java/org/mms/service/impl/OutboundServiceImpl.java
package org.mms.service.impl;

import org.mms.exception.BusinessException;
import org.mms.pojo.entity.Material;
import org.mms.pojo.entity.MaterialOutbound;
import org.mms.pojo.entity.User;
import org.mms.pojo.request.MaterialOutboundRequest;
import org.mms.pojo.request.MaterialOutboundReviewRequest;
import org.mms.repository.MaterialRepository;
import org.mms.repository.OutboundRepository;
import org.mms.repository.UserLookup;
import org.mms.service.OutboundService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional
public class OutboundServiceImpl implements OutboundService {
    @Autowired
    private StockLedger ledger;
    @Autowired
    private OutboundRepository outboundRepository;
    @Autowired
    private MaterialRepository materialRepository;
    @Autowired
    private UserLookup userRepository;

    @Override
    public List<MaterialOutbound> list() {
        return outboundRepository.findAll();
    }

    @Override
    public MaterialOutbound getById(Long id) {
        return outboundRepository.findById(id)
                .orElseThrow(() -> new BusinessException("出库记录不存在"));
    }

    @Override
    public MaterialOutbound create(MaterialOutboundRequest request, Long actorId) {
        StockLedger.requirePositive(request.getQuantity());

        MaterialOutbound entity = new MaterialOutbound();

        Material material = materialRepository.findById(request.getMaterialId())
                .orElseThrow(() -> new BusinessException("物资不存在"));

        User operator = userRepository.findById(actorId)
                .orElseThrow(() -> new BusinessException("操作人不存在"));

        if (material.getQuantity() < request.getQuantity()) {
            throw new BusinessException("物资数量不足，无法出库");
        }

        entity.setOutboundNumber(StockLedger.number("OUT"));
        entity.setMaterial(material);
        entity.setQuantity(request.getQuantity());
        entity.setOperator(operator);
        entity.setReviewer(null);
        entity.setStatus("待审核");
        return outboundRepository.save(entity);
    }

    @Override
    public MaterialOutbound update(MaterialOutboundRequest request, Long actorId) {
        StockLedger.requirePositive(request.getQuantity());
        MaterialOutbound entity = outboundRepository.findLockedById(request.getId())
                .orElseThrow(() -> new BusinessException("出库记录不存在"));
        if (!entity.getOperator().getId().equals(actorId)) {
            throw new BusinessException("仅提交人可以修改或删除单据");
        }

        if (!"待审核".equals(entity.getStatus())) {
            throw new BusinessException("只能编辑待审核状态的记录");
        }


        Material material = materialRepository.findById(request.getMaterialId())
                .orElseThrow(() -> new BusinessException("物资不存在"));

        User operator = userRepository.findById(actorId)
                .orElseThrow(() -> new BusinessException("操作人不存在"));

        if (material.getQuantity() < request.getQuantity()) {
            throw new BusinessException("物资数量不足，无法出库");
        }
        entity.setMaterial(material);
        entity.setQuantity(request.getQuantity());
        entity.setOperator(operator);
        return outboundRepository.save(entity);
    }

    @Override
    public void delete(Long id, Long actorId) {
        MaterialOutbound entity = outboundRepository.findLockedById(id)
                .orElseThrow(() -> new BusinessException("出库记录不存在"));
        if (!entity.getOperator().getId().equals(actorId)) {
            throw new BusinessException("仅提交人可以修改或删除单据");
        }
        if (!"待审核".equals(entity.getStatus())) {
            throw new BusinessException("只能删除待审核状态的记录");
        }
        outboundRepository.deleteById(id);
    }

    @Override
    public MaterialOutbound review(MaterialOutboundReviewRequest request, Long reviewerId) {
        MaterialOutbound entity = outboundRepository.findLockedById(request.getId())
                .orElseThrow(() -> new BusinessException("出库记录不存在"));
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
            throw new BusinessException("不能审核自己提交的出库记录，请由其他人员审核");
        }
        String normalizedStatus = normalizeReviewStatus(request.getStatus());
        if (normalizedStatus == null) {
            throw new BusinessException("无效的审核状态，只能是 '通过' 或 '拒绝'");
        }
        if ("通过".equals(normalizedStatus)) {
            if (entity.getApplicationId() != null) {
                throw new BusinessException("该出库记录来源于申请审批，库存已在申请审核通过时扣减，无需重复审核通过扣库存");
            }
            ledger.issue(entity, reviewerId);
        }
        entity.setStatus(normalizedStatus);
        entity.setReviewer(reviewer);
        return outboundRepository.save(entity);
    }

    @Override
    public String getNextCandidateNumber() {
        return StockLedger.number("OUT");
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
}
