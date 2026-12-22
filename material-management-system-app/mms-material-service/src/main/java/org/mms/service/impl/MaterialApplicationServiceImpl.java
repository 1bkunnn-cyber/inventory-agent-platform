package org.mms.service.impl;

import org.mms.exception.BusinessException;
import org.mms.pojo.dto.MaterialApplicationDto;
import org.mms.pojo.entity.Material;
import org.mms.pojo.entity.MaterialApplication;
import org.mms.pojo.entity.MaterialOutbound;
import org.mms.pojo.entity.User;
import org.mms.pojo.request.MaterialApplicationCreateRequest;
import org.mms.pojo.request.MaterialApplicationReviewRequest;
import org.mms.pojo.request.MaterialApplicationUpdateRequest;
import org.mms.repository.MaterialApplicationRepository;
import org.mms.repository.MaterialRepository;
import org.mms.repository.OutboundRepository;
import org.mms.repository.UserLookup;
import org.mms.service.MaterialApplicationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@Transactional
public class MaterialApplicationServiceImpl implements MaterialApplicationService {

    @Autowired
    private StockLedger ledger;
    @Autowired
    private MaterialApplicationRepository applicationRepository;
    @Autowired
    private MaterialRepository materialRepository;
    @Autowired
    private UserLookup userRepository;
    @Autowired
    private OutboundRepository outboundRepository;

    private static final String STATUS_PENDING = "待审核";
    private static final String STATUS_APPROVED = "通过";
    private static final String STATUS_REJECTED = "未通过";
    private static final String STATUS_REJECTED_ALT = "拒绝";

    @Override
    public List<MaterialApplication> list() {
        List<MaterialApplication> all = applicationRepository.findAll();
        all.sort((a, b) -> {
            if ("紧急".equals(a.getUrgency()) && !"紧急".equals(b.getUrgency())) return -1;
            if (!"紧急".equals(a.getUrgency()) && "紧急".equals(b.getUrgency())) return 1;
            return b.getCreateTime().compareTo(a.getCreateTime());
        });
        return all;
    }

    @Override
    public MaterialApplication getById(Long id) {
        return applicationRepository.findById(id)
                .orElseThrow(() -> new BusinessException("物资申请记录不存在"));
    }

    @Override
    public MaterialApplication create(MaterialApplicationCreateRequest request, Long actorId) {
        StockLedger.requirePositive(request.getQuantity());
        Material material = materialRepository.findById(request.getMaterialId())
                .orElseThrow(() -> new BusinessException("物资不存在 (ID: " + request.getMaterialId() + ")"));

        // 库存检查
        if (material.getQuantity() < request.getQuantity()) {
            throw new BusinessException(String.format("物资 '%s' 库存不足 (当前库存: %d)",
                    material.getName(), material.getQuantity()));
        }

        User applicant = userRepository.findById(actorId)
                .orElseThrow(() -> new BusinessException("指定的申请员工不存在 (ID: " + actorId + ")"));

        MaterialApplication application = new MaterialApplication();
        application.setMaterial(material);
        application.setQuantity(request.getQuantity());
        application.setApplicant(applicant);
        application.setApplyReason(request.getApplyReason());
        application.setStatus(STATUS_PENDING);
        application.setUrgency(request.getUrgency() != null ? request.getUrgency() : "普通");

        return applicationRepository.save(application);
    }

    @Override
    public MaterialApplication update(MaterialApplicationUpdateRequest request, Long actorId) {
        StockLedger.requirePositive(request.getQuantity());
        MaterialApplication application = applicationRepository.findLockedById(request.getId())
                .orElseThrow(() -> new BusinessException("物资申请记录不存在"));
        if (!application.getApplicant().getId().equals(actorId)) {
            throw new BusinessException("仅提交人可以修改或删除单据");
        }

        // 检查是否为“待审核”状态
        if (!STATUS_PENDING.equals(application.getStatus())) {
            throw new BusinessException("只能修改状态为 '待审核' 的申请");
        }

        Material material = materialRepository.findById(request.getMaterialId())
                .orElseThrow(() -> new BusinessException("物资不存在 (ID: " + request.getMaterialId() + ")"));

        // 再次检查库存
        if (material.getQuantity() < request.getQuantity()) {
            // 如果修改了物资或直接设置的数量大于库存
            throw new BusinessException(String.format("物资 '%s' 库存不足 (当前库存: %d, 申请数量: %d)",
                    material.getName(), material.getQuantity(), request.getQuantity()));
        }

        application.setMaterial(material);
        application.setQuantity(request.getQuantity());
        application.setApplyReason(request.getApplyReason());
        if (request.getUrgency() != null) {
            application.setUrgency(request.getUrgency());
        }

        return applicationRepository.save(application);
    }


    @Override
    public MaterialApplication review(MaterialApplicationReviewRequest request, Long reviewerId) {
        MaterialApplication application = applicationRepository.findLockedById(request.getId())
                .orElseThrow(() -> new BusinessException("物资申请记录不存在"));

        if (application.getReviewer() != null && application.getReviewer().getId().equals(reviewerId)
                && application.getStatus().equals(normalizeReviewStatus(request.getStatus()))) {
            return application;
        }
        if (!STATUS_PENDING.equals(application.getStatus())) {
            throw new BusinessException("只能审核状态为 '待审核' 的申请");
        }

        User reviewer = userRepository.findById(reviewerId)
                .orElseThrow(() -> new BusinessException("审核人不存在 (ID: " + reviewerId + ")"));

        String normalizedStatus = normalizeReviewStatus(request.getStatus());
        if (normalizedStatus == null) {
            throw new BusinessException("无效的审核状态，只能是 '通过' 或 '未通过'");
        }

        if (application.getApplicant().getId().equals(reviewerId)) {
            throw new BusinessException("审核人不能与申请人为同一人，请指定其他人员审核");
        }

        if (STATUS_APPROVED.equals(normalizedStatus)) {
            MaterialOutbound outbound = new MaterialOutbound();
            outbound.setApplicationId(application.getId());
            outbound.setOutboundNumber(StockLedger.number("OUT"));
            // Lock the parent before the outbound FK check takes a shared lock in InnoDB.
            Material locked = materialRepository.findLockedById(application.getMaterial().getId())
                    .orElseThrow(() -> new BusinessException("物资不存在"));
            outbound.setMaterial(locked);
            outbound.setQuantity(application.getQuantity());
            outbound.setOperator(reviewer);
            outbound.setReviewer(reviewer);
            outbound.setStatus(STATUS_APPROVED);
            outboundRepository.saveAndFlush(outbound);
            ledger.issue(outbound, reviewerId);
        }

        application.setReviewer(reviewer);
        application.setStatus(normalizedStatus);
        application.setReviewComments(request.getReviewComments());
        application.setReviewTime(LocalDateTime.now());

        return applicationRepository.save(application);
    }

    private String normalizeReviewStatus(String status) {
        if (status == null) {
            return null;
        }
        if (STATUS_APPROVED.equals(status) || "APPROVED".equalsIgnoreCase(status)) {
            return STATUS_APPROVED;
        }
        if (STATUS_REJECTED.equals(status) || STATUS_REJECTED_ALT.equals(status) || "REJECTED".equalsIgnoreCase(status)) {
            return STATUS_REJECTED;
        }
        return null;
    }

    @Override
    public void delete(Long id, Long actorId) {
        MaterialApplication application = applicationRepository.findLockedById(id)
                .orElseThrow(() -> new BusinessException("物资申请记录不存在 (ID: " + id + ")"));
        if (!application.getApplicant().getId().equals(actorId)) {
            throw new BusinessException("仅提交人可以修改或删除单据");
        }

        if (!STATUS_PENDING.equals(application.getStatus())) {
            throw new BusinessException("只能删除状态为 '待审核' 的申请");
        }
        applicationRepository.deleteById(id);
    }
}
