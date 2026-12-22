package org.mms.pojo.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class MaterialOutboundDto {
    private Long id;
    private Long applicationId;
    private Long materialId;
    private String outboundNumber;
    private int quantity;
    private Long operatorId;
    private Long reviewerId;
    private String status;
    private LocalDateTime outboundTime;
}
