package org.mms.pojo.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.mms.pojo.dto.PermissionDto;

@Entity
@Table(name = "permission")
@Data
public class Permission {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "permission_key", nullable = false)
    private String permissionKey;

    public PermissionDto convertToDto() {
        PermissionDto dto = new PermissionDto();
        dto.setId(id);
        dto.setUserId(userId);
        dto.setPermissionKey(permissionKey);
        return dto;
    }

    public static Permission convertFromDto(PermissionDto dto) {
        if (dto == null) {
            return null;
        }
        Permission permission = new Permission();
        permission.setId(dto.getId());
        permission.setUserId(dto.getUserId());
        permission.setPermissionKey(dto.getPermissionKey());
        return permission;
    }
}