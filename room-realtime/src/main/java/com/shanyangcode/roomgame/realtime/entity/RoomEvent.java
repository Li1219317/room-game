package com.shanyangcode.roomgame.realtime.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 对局事件日志：只追加不更新，权威状态在 Redis，这张表用于复盘与断线补帧
 */
@Data
@TableName("room_event")
public class RoomEvent {

    @TableId(type = IdType.INPUT)
    private Long id;

    private Long roomId;

    /** 房间内自增序号 */
    private Integer seq;

    private String type;

    private Long userId;

    private String payload;

    private Date createTime;
}
