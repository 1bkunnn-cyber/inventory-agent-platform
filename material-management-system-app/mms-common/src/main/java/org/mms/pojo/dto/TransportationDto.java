// ./src/main/java/org/mms/pojo/dto/TransportationDto.java
package org.mms.pojo.dto;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class TransportationDto {
    private boolean completed;
    private Long id;
    private Long vehicleId;
    private String vehicleLicensePlate;
    private String destination;
    private LocalDateTime expectedFinishTime;
    private LocalDateTime createTime;
}