package org.mms.service;

import org.mms.pojo.entity.Feedback;
import org.mms.pojo.request.FeedbackCreateRequest;
import org.mms.pojo.request.FeedbackReplyRequest;

import java.util.List;

public interface FeedbackService {
    List<Feedback> list();
    List<Feedback> listBySubmitterId(Long submitterId);
    Feedback getById(Long id);
    Feedback create(FeedbackCreateRequest request);
    Feedback replyTo(FeedbackReplyRequest request);
    void delete(Long id);
}