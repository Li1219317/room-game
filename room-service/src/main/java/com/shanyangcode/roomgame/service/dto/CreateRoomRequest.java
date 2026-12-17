package com.shanyangcode.roomgame.service.dto;

import lombok.Data;

@Data
public class CreateRoomRequest {
    /** 房间名，可为空，默认用昵称 + 的房间 */
    private String name;
}
