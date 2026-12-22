package org.mms.pojo.request;

import lombok.Data;

@Data
public class AnnouncementRequest {
    private Long id;
    private String title;
    private String content;
}