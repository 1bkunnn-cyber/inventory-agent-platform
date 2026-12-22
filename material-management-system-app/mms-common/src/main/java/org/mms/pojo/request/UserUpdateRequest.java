package org.mms.pojo.request;

import lombok.Data;

@Data
public class UserUpdateRequest {
    private Long id;
    private String oldPassword;
    private String password;
}