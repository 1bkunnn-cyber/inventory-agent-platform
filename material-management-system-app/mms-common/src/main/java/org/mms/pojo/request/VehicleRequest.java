package org.mms.pojo.request;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class VehicleRequest {
    private Long id;
    private String vehicleId;
    private String brand;
    private String model;
    private String licensePlate;
    private String status;
    private LocalDateTime createTime;
}