package org.mms.service.impl;

import org.mms.security.CurrentUser;

import org.mms.exception.BusinessException;
import org.mms.pojo.entity.Feedback;
import org.mms.pojo.entity.User;
import org.mms.pojo.request.FeedbackCreateRequest;
import org.mms.pojo.request.FeedbackReplyRequest;
import org.mms.repository.FeedbackRepository;
import org.mms.service.FeedbackService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class FeedbackServiceImpl implements FeedbackService {
    @Autowired
    private CurrentUser actor;

    @Autowired
    private FeedbackRepository feedbackRepository;
    @Override
    @Transactional(readOnly = true)
    public List<Feedback> list() {
        actor.check(canReadAll());
        return feedbackRepository.findAll();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Feedback> listBySubmitterId(Long submitterId) {
        actor.check(actor.id().equals(submitterId) || canReadAll());
        return feedbackRepository.findBySubmitterIdOrderByCreateTimeDesc(submitterId);
    }

    @Override
    @Transactional(readOnly = true)
    public Feedback getById(Long id) {
        Feedback entry = feedbackRepository.findById(id)
                .orElseThrow(() -> new BusinessException("反馈记录不存在 (ID: " + id + ")"));
        actor.check(actor.id().equals(entry.getSubmitter().getId()) || canReadAll());
        return entry;
    }

    private boolean canReadAll() {
        return actor.has("feedback_reply") || actor.has("/feedback-manage");
    }

    @Override
    @Transactional
    public Feedback create(FeedbackCreateRequest request) {
        User submitter = actor.user();
        actor.check(request.getSubmitterId() == null || submitter.getId().equals(request.getSubmitterId()));
        if (request.getContent() == null || request.getContent().trim().isEmpty()) {
            throw new BusinessException("反馈内容不能为空");
        }

        Feedback feedback = new Feedback();
        feedback.setContent(request.getContent());
        feedback.setSubmitter(submitter);

        return feedbackRepository.save(feedback);
    }

    @Override
    @Transactional
    public Feedback replyTo(FeedbackReplyRequest request) {
        Feedback feedback = feedbackRepository.findById(request.getId())
                .orElseThrow(() -> new BusinessException("反馈记录不存在 (ID: " + request.getId() + ")"));

        actor.require("feedback_reply");
        User replier = actor.user();
        actor.check(request.getReplierId() == null || replier.getId().equals(request.getReplierId()));
        actor.check(actor.manager() || !feedback.getSubmitter().getId().equals(replier.getId()));
        if (request.getReply() == null || request.getReply().trim().isEmpty()) {
            throw new BusinessException("回复内容不能为空");
        }

        feedback.setReply(request.getReply());
        feedback.setReplier(replier);
        feedback.setReplyTime(LocalDateTime.now());

        return feedbackRepository.save(feedback);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        actor.require("feedback_reply");
        feedbackRepository.deleteById(id);
    }
}
