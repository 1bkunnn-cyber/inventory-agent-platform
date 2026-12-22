package org.mms.pojo.entity;

import lombok.Data;
import jakarta.persistence.*;
import org.mms.pojo.dto.MaterialTypeDto;
import org.springframework.beans.BeanUtils;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "material_types")
public class MaterialType {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String typeNumber;
    private String name;
    private String description;
    private LocalDateTime createTime;

    @PrePersist
    protected void onCreate() {
        createTime = LocalDateTime.now();
    }

    public MaterialTypeDto convert() {
        MaterialTypeDto materialTypeDto = new MaterialTypeDto();
        BeanUtils.copyProperties(this, materialTypeDto);
        return materialTypeDto;
    }
}