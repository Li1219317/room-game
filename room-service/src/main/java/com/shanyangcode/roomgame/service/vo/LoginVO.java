package com.shanyangcode.roomgame.service.vo;

import lombok.Data;

/**
 * 登录结果。userId 用字符串返回，避免前端 JS 处理 19 位长整型精度丢失
 */
@Data
public class LoginVO {
    private String userId;
    private String nickname;
    private String token;
}
