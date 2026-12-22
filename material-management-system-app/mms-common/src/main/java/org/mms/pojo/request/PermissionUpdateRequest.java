package org.mms.pojo.request;

import lombok.Data;

import java.util.List;

@Data
public class PermissionUpdateRequest {
    Long userId;
    List<String> permissions;
}
