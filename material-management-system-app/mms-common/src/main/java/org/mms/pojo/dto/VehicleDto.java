package org.mms.pojo.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class VehicleDto {
    private Long id;
    private String vehicleId;
    private String brand;
    private String model;
    private String licensePlate;
    private String status;
    private LocalDateTime createTime;
}