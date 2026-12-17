package com.shanyangcode.roomgame.realtime.state;

/**
 * Redis 键名统一在这里拼接，避免写入端和读取端拼错前缀
 */
public final class RoomKeys {

    private RoomKeys() {
    }

    /** 权威对局状态：Hash */
    public static String state(Long roomId) {
        return "room:" + roomId + ":state";
    }

    /** 在线玩家集合：Set，跨节点判断房间里有几个人在线 */
    public static String online(Long roomId) {
        return "room:" + roomId + ":online";
    }

    /** 房间事件广播频道：Pub/Sub */
    public static String channel(Long roomId) {
        return "room:event:" + roomId;
    }
}
