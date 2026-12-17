package com.shanyangcode.roomgame.realtime.broadcast;

import com.shanyangcode.roomgame.realtime.manage.RoomChannelManager;
import com.shanyangcode.roomgame.realtime.state.RoomKeys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.nio.charset.StandardCharsets;

/**
 * 订阅房间事件频道，把事件推给本机连接
 * 注意：发布节点自己也会收到这条消息，所以「发布」和「下发」共用同一条路径，代码只有一份
 */
@Slf4j
@Component
public class RoomBroadcastSubscriber implements MessageListener {

    @Resource
    private RoomChannelManager channelManager;

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        Long roomId = parseRoomId(channel);
        if (roomId == null) {
            log.warn("无法解析房间频道的 roomId: {}", channel);
            return;
        }
        channelManager.sendToRoom(roomId, body);
    }

    /**
     * 频道格式：room:event:{roomId}
     */
    private Long parseRoomId(String channel) {
        int index = channel.lastIndexOf(':');
        if (index < 0 || index == channel.length() - 1) {
            return null;
        }
        try {
            return Long.valueOf(channel.substring(index + 1));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
