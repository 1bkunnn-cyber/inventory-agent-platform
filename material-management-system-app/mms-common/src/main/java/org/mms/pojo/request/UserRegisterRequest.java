package org.mms.pojo.request;

import lombok.Data;

@Data
public class UserRegisterRequest {
    private String username;
    @lombok.ToString.Exclude
    private String password;
    @lombok.ToString.Exclude
    private String inviteCode;
    private String position;
}