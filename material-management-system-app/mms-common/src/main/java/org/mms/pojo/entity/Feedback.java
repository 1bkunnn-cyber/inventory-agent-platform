package org.mms.pojo.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.mms.pojo.dto.FeedbackDto;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "feedbacks")
public class Feedback {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String content;

    @ManyToOne
    @JoinColumn(name = "submitter_id", nullable = false)
    private User submitter;

    @Column(name = "create_time", nullable = false)
    private LocalDateTime createTime;

    @Column(columnDefinition = "TEXT")
    private String reply;

    @ManyToOne
    @JoinColumn(name = "replier_id")
    private User replier;

    @Column(name = "reply_time")
    private LocalDateTime replyTime;

    @PrePersist
    protected void onCreate() {
        createTime = LocalDateTime.now();
    }

    public FeedbackDto convert() {
        FeedbackDto dto = new FeedbackDto();
        dto.setId(id);
        dto.setContent(content);
        dto.setSubmitterId(submitter != null ? submitter.getId() : null);
        dto.setSubmitterName(submitter != null ? submitter.getPosition() : null);
        dto.setCreateTime(createTime);
        dto.setReply(reply);
        dto.setReplierId(replier != null ? replier.getId() : null);
        dto.setReplierName(replier != null ? replier.getPosition() : null);
        dto.setReplyTime(replyTime);
        return dto;
    }
}