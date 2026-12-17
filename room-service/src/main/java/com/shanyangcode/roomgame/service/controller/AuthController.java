package com.shanyangcode.roomgame.service.controller;

import com.shanyangcode.roomgame.service.common.Result;
import com.shanyangcode.roomgame.service.dto.LoginRequest;
import com.shanyangcode.roomgame.service.biz.AuthService;
import com.shanyangcode.roomgame.service.vo.LoginVO;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    @Resource
    private AuthService authService;

    /** 演示登录：传昵称即登录，返回 token 供后续 HTTP 头与 WebSocket 查询参数使用 */
    @PostMapping("/login")
    public Result<LoginVO> login(@RequestBody LoginRequest request) {
        return Result.success(authService.login(request));
    }
}
