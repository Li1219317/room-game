package com.shanyangcode.roomgame.service.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 玩家（演示用：只填昵称，不做账号密码）
 */
@Data
@TableName("game_user")
public class GameUser {

    /** 雪花 ID */
    @TableId(type = IdType.INPUT)
    private Long id;

    private String nickname;

    private Date createTime;
}
