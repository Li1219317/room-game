package com.shanyangcode.roomgame.service.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 房间。注意：这里只存房间的生命周期信息，
 * 对局中的棋盘 / 回合 / 胜负属于高频变化的实时状态，统一放在 Redis，由 room-realtime 独占写入
 */
@Data
@TableName("room")
public class Room {

    @TableId(type = IdType.INPUT)
    private Long id;

    /** 6 位房间码，用户输入它加入房间 */
    private String roomCode;

    private String name;

    private Long ownerId;

    /** 0-等待玩家 1-对局中 2-已结束 */
    private Integer status;

    private Date createTime;

    private Date updateTime;
}
