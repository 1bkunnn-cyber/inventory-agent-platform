package org.mms.pojo.request;

import lombok.Data;

@Data
public class FeedbackReplyRequest {
    private Long id; // ID of the feedback to reply to
    private String reply; // The reply content
    private Long replierId; // ID of the employee (User) making the reply
}