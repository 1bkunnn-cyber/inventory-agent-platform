// ./src/main/java/org/mms/pojo/entity/Transportation.java
package org.mms.pojo.entity;

import lombok.Data;
import jakarta.persistence.*;
import org.mms.pojo.dto.TransportationDto;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "transportations")
public class Transportation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private boolean completed;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_id", nullable = false)
    private Vehicle vehicle;

    private String destination;
    private LocalDateTime expectedFinishTime;
    private LocalDateTime createTime;

    @PrePersist
    protected void onCreate() {
        createTime = LocalDateTime.now();
    }

    public TransportationDto convert() {
        TransportationDto transportationDto = new TransportationDto();
        transportationDto.setId(id);
        transportationDto.setCompleted(completed);
        transportationDto.setVehicleId(vehicle != null ? vehicle.getId() : null);
        transportationDto.setVehicleLicensePlate(vehicle != null ? vehicle.getLicensePlate() : null);
        transportationDto.setDestination(destination);
        transportationDto.setExpectedFinishTime(expectedFinishTime);
        transportationDto.setCreateTime(createTime);
        return transportationDto;
    }
}