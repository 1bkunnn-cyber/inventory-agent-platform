package org.mms.pojo.request;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class MaterialOutboundRequest {
    private Long id;
    private Long materialId;
    private String outboundNumber;
    private int quantity;
    private Long operatorId;
    private Long reviewerId;
    private String status;
    private LocalDateTime outboundTime;
}