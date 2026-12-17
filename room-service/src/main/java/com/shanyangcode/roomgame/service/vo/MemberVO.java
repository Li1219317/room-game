package com.shanyangcode.roomgame.service.vo;

import lombok.Data;

@Data
public class MemberVO {
    private String userId;
    private String nickname;
    /** 1-黑 2-白 */
    private Integer seat;
}
