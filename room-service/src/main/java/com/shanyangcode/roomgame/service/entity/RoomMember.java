package com.shanyangcode.roomgame.service.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 房间成员（座位）。seat=1 执黑先手，seat=2 执白
 */
@Data
@TableName("room_member")
public class RoomMember {

    @TableId(type = IdType.INPUT)
    private Long id;

    private Long roomId;

    private Long userId;

    /** 1-黑 2-白 */
    private Integer seat;

    /** 昵称冗余一份：实时服务要频繁渲染玩家名，避免每次都回查玩家表 */
    private String nickname;

    private Date createTime;
}
