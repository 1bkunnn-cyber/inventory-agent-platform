package org.mms.pojo.request;

import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class MaterialInboundRequest {
    private Long id;
    private String inboundNumber;
    private Long materialId;
    private int quantity;
    private String status;
    private Long reviewerId;
    private Long operatorId;
    private LocalDateTime inboundTime;
    private LocalDate expirationDate;
}