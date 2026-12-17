package com.shanyangcode.roomgame.realtime.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 房间成员（只读）：接入层用它做「这个用户是否真的在这个房间」的校验
 * 读多写少且只有一次查询，直接读库比同步调用 room-service 少一次网络跳数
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

    private String nickname;

    private Date createTime;
}
