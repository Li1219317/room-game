package com.shanyangcode.roomgame.realtime.state;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 房间实时状态快照：Redis Hash 的内存映射，也是下发给客户端的房间状态结构
 * userId 一律用字符串，避免前端 JS 处理 19 位长整型精度丢失
 */
@Data
public class RoomSnapshot {

    private String roomId;

    /** WAITING-等待对手 PLAYING-对局中 FINISHED-已结束 */
    private String status;

    /** 225 个字符的棋盘，'0' 空 '1' 黑 '2' 白，下标 = y * 15 + x */
    private String board;

    private String turnUserId;

    private String blackUserId;

    private String whiteUserId;

    private String blackName;

    private String whiteName;

    /** 赢家 userId，未结束为空串 */
    private String winner;

    private Integer seq;

    /** 最后一手的位置下标，-1 表示还没有落子 */
    private Integer lastMove;

    /** 当前在线玩家（跨节点，取自 Redis Set） */
    private List<String> onlineUserIds = new ArrayList<>();

    /**
     * 该玩家在这局里执什么颜色：'1' 黑 / '2' 白 / '0' 不是本局玩家
     */
    public String colorOf(String userId) {
        if (userId == null) {
            return "0";
        }
        if (userId.equals(blackUserId)) {
            return "1";
        }
        if (userId.equals(whiteUserId)) {
            return "2";
        }
        return "0";
    }

    /**
     * 对手的 userId
     */
    public String opponentOf(String userId) {
        return userId != null && userId.equals(blackUserId) ? whiteUserId : blackUserId;
    }
}
