package org.mms.pojo.dto;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class FeedbackDto {
    private Long id;
    private String content;
    private Long submitterId; // ID of the user who submitted
    private String submitterName; // Real name of the submitter
    private LocalDateTime createTime;
    private String reply; // Reply content
    private Long replierId; // ID of the employee (User) who replied
    private String replierName; // Real name of the replier
    private LocalDateTime replyTime;
}