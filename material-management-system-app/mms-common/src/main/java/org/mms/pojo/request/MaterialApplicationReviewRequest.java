package org.mms.pojo.request;

import lombok.Data;

@Data
public class MaterialApplicationReviewRequest {
    private Long id;
    private String status;
    private String reviewComments;
}