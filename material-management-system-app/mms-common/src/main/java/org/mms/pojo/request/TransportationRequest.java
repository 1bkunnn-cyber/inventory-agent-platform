package org.mms.pojo.request;

import lombok.Data;

@Data
public class TransportationRequest {
    private Long id;
    private Long vehicleId;
    private String destination;
    private Integer expectedMinutes;
}