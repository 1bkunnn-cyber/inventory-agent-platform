package org.mms.pojo.dto;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class NewsDto {
    private Long id;
    private String title;
    private String content;
    private String coverUrl;
    private LocalDateTime createTime;
}