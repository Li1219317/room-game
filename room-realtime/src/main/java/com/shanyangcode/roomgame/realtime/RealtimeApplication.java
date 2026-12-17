package com.shanyangcode.roomgame.realtime;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 房间长连接服务启动类
 * 没有 Tomcat：spring.main.web-application-type=none，对外只暴露 Netty 的 WebSocket 端口
 * 职责：维护连接、校验落子规则、写 Redis 权威状态、把事件广播给各节点上的玩家
 */
@SpringBootApplication
@MapperScan("com.shanyangcode.roomgame.realtime.mapper")
public class RealtimeApplication {

    public static void main(String[] args) {
        SpringApplication.run(RealtimeApplication.class, args);
    }
}
