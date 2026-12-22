package org.mms.pojo.dto;

import lombok.Data;

@Data
public class PermissionDto {
    private Long id;
    private Long userId;
    private String permissionKey;
}