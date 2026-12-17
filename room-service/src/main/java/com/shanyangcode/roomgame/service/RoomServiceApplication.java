package com.shanyangcode.roomgame.service;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 房间业务服务启动类
 * 职责：登录签发 JWT、建房、加入房间、房间详情（只负责 MySQL 里的房间/成员数据，不碰实时对局状态）
 */
@SpringBootApplication
@MapperScan("com.shanyangcode.roomgame.service.mapper")
public class RoomServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(RoomServiceApplication.class, args);
    }
}
