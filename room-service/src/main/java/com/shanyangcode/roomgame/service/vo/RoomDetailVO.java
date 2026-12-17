package com.shanyangcode.roomgame.service.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class RoomDetailVO {
    private String id;
    private String roomCode;
    private String name;
    /** 0-等待玩家 1-对局中 2-已结束 */
    private Integer status;
    private String ownerId;
    private String blackUserId;
    private String whiteUserId;
    private List<MemberVO> members = new ArrayList<>();
}
