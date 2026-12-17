package com.shanyangcode.roomgame.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 房间对战网关启动类
 * 职责：统一入口 + JWT 鉴权 + 路由到 room-service（HTTP）/ room-realtime-ws（WebSocket）
 */
@SpringBootApplication
public class RoomGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(RoomGatewayApplication.class, args);
    }
}
