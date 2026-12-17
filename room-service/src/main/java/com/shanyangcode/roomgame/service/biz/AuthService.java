package com.shanyangcode.roomgame.service.biz;

import cn.hutool.core.lang.Snowflake;
import com.shanyangcode.roomgame.service.common.BizException;
import com.shanyangcode.roomgame.service.dto.LoginRequest;
import com.shanyangcode.roomgame.service.entity.GameUser;
import com.shanyangcode.roomgame.service.mapper.GameUserMapper;
import com.shanyangcode.roomgame.service.util.JwtUtil;
import com.shanyangcode.roomgame.service.vo.LoginVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.Date;

/**
 * 演示用登录：只填昵称，落一条玩家记录后签发 JWT
 * 真实项目这里是手机号 + 验证码 / 密码，本模块刻意省略，把复杂度留给房间和实时链路
 */
@Slf4j
@Service
public class AuthService {

    @Resource
    private GameUserMapper gameUserMapper;

    @Resource
    private Snowflake snowflake;

    @Resource
    private JwtUtil jwtUtil;

    public LoginVO login(LoginRequest request) {
        String nickname = request == null || request.getNickname() == null ? "" : request.getNickname().trim();
        if (nickname.isEmpty()) {
            throw new BizException("昵称不能为空");
        }
        if (nickname.length() > 20) {
            throw new BizException("昵称最长 20 个字符");
        }

        GameUser user = new GameUser();
        user.setId(snowflake.nextId());
        user.setNickname(nickname);
        user.setCreateTime(new Date());
        gameUserMapper.insert(user);

        LoginVO vo = new LoginVO();
        vo.setUserId(String.valueOf(user.getId()));
        vo.setNickname(nickname);
        vo.setToken(jwtUtil.generate(String.valueOf(user.getId())));
        log.info("玩家登录成功: id={}, nickname={}", user.getId(), nickname);
        return vo;
    }
}
