package org.mms.pojo.dto;

import lombok.Data;

@Data
public class UserDto {
    private Long id;
    private String username;
    private String position;
    private String role;
    private String token;
}
