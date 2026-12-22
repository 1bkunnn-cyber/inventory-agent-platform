package org.mms.service;

import org.mms.pojo.entity.Permission;

import java.util.List;

public interface PermissionService {
    List<Permission> findAll();
    List<Permission> update(Long userId, List<String> permissionKeys);

}
