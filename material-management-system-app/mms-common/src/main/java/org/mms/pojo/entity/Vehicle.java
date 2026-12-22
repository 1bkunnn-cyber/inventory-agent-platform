package org.mms.pojo.entity;

import lombok.Data;
import jakarta.persistence.*;
import org.mms.pojo.dto.VehicleDto;
import org.springframework.beans.BeanUtils;

import java.time.LocalDateTime;
import java.util.Objects;

@Data
@Entity
@Table(name = "vehicles")
public class Vehicle {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String vehicleId;
    private String brand;
    private String model;
    private String licensePlate;
    private String status;
    private Long currentTransportationId;
    private LocalDateTime createTime;

    @PrePersist
    protected void onCreate() {
        createTime = LocalDateTime.now();
    }

    public VehicleDto convert() {
        VehicleDto dto = new VehicleDto();
        BeanUtils.copyProperties(this, dto);
        return dto;
    }

    public static final String STATUS_AVAILABLE = "可用";
    public static final String STATUS_IN_USE = "使用中";
    public static final String STATUS_MAINTENANCE = "维修中";

    public boolean isAvailable() {
        return Objects.equals(this.status, STATUS_AVAILABLE);
    }
}