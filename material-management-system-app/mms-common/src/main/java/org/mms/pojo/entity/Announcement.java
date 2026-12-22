package org.mms.pojo.entity;

import lombok.Data;
import jakarta.persistence.*;
import org.mms.pojo.dto.AnnouncementDto;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "announcements")
public class Announcement {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String title;
    private String content;
    private LocalDateTime createTime;

    @PrePersist
    protected void onCreate() {
        createTime = LocalDateTime.now();
    }

    public AnnouncementDto convert2Dto() {
        AnnouncementDto announcementDto = new AnnouncementDto();
        announcementDto.setId(id);
        announcementDto.setTitle(title);
        announcementDto.setContent(content);
        announcementDto.setCreateTime(createTime);
        return announcementDto;
    }
}