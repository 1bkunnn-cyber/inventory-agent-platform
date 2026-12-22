package org.mms.pojo.request;

import lombok.Data;

@Data
public class FeedbackCreateRequest {
    private String content;
    private Long submitterId; // ID of the user submitting the feedback
}