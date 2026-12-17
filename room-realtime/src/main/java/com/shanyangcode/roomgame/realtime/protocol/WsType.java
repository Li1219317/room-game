package com.shanyangcode.roomgame.realtime.protocol;

/**
 * WebSocket 消息类型常量。统一信封：{"type":"MOVE","data":{...}}
 */
public final class WsType {

    private WsType() {
    }

    // ===== 客户端 -> 服务端 =====
    /** 进入房间，data: {roomId} */
    public static final String JOIN = "JOIN";
    /** 落子，data: {x, y} */
    public static final String MOVE = "MOVE";
    /** 补帧，data: {sinceSeq} */
    public static final String SYNC = "SYNC";
    public static final String PING = "PING";
    public static final String LEAVE = "LEAVE";

    // ===== 服务端 -> 客户端 =====
    /** 加入成功，data: 完整快照 */
    public static final String JOINED = "JOINED";
    /** 开局，data: 完整快照 */
    public static final String GAME_START = "GAME_START";
    /** 落子广播，data: {seq,x,y,color,userId,win,status,nextTurnUserId,winner} */
    public static final String MOVE_EVENT = "MOVE";
    /** 上下线通知，data: {userId, online, onlineUserIds} */
    public static final String PRESENCE = "PRESENCE";
    /** 补帧结果，data: {events:[...]} */
    public static final String EVENTS = "EVENTS";
    public static final String PONG = "PONG";
    public static final String ERROR = "ERROR";
}
