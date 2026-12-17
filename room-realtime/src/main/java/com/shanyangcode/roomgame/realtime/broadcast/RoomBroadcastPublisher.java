package com.shanyangcode.roomgame.realtime.broadcast;

import com.shanyangcode.roomgame.realtime.state.RoomKeys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * 事件发布器：把「谁在哪个房间做了什么」丢进 Redis 频道
 * 单机部署时它就是一条本地推送；多节点部署时它自动变成跨节点广播，业务代码不用改
 */
@Slf4j
@Component
public class RoomBroadcastPublisher {

    @Resource(name = "stringRedisTemplate")
    private StringRedisTemplate redisTemplate;

    public void publish(Long roomId, String json) {
        try {
            redisTemplate.convertAndSend(RoomKeys.channel(roomId), json);
        } catch (Exception e) {
            // 广播失败不影响状态已写入 Redis 的事实，客户端可通过 SYNC 补偿
            log.error("房间事件广播失败: roomId={}", roomId, e);
        }
    }
}
