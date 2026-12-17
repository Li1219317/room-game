package com.shanyangcode.roomgame.realtime.manage;

import io.netty.channel.Channel;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.util.AttributeKey;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本机房间连接表：roomId -> 本节点上的 Channel 集合
 *
 * 只存「本机连接」，不存全局状态：
 * 每个节点只知道连在自己身上的玩家，广播时由 Redis 频道把事件送到所有节点，各节点再推给本地连接
 */
@Slf4j
@Component
public class RoomChannelManager {

    /** 连接上绑定的房间 ID，断线清理时靠它找到房间 */
    public static final AttributeKey<Long> ROOM_ID = AttributeKey.valueOf("roomId");
    /** 连接上绑定的玩家 ID，握手阶段写入 */
    public static final AttributeKey<String> USER_ID = AttributeKey.valueOf("userId");

    private final Map<Long, Set<Channel>> roomChannels = new ConcurrentHashMap<>();

    /**
     * 登记连接。重复加入同一房间时会自动去重
     */
    public void join(Long roomId, Channel channel) {
        Long current = channel.attr(ROOM_ID).get();
        if (current != null && !current.equals(roomId)) {
            leave(channel);
        }
        roomChannels.computeIfAbsent(roomId, key -> ConcurrentHashMap.newKeySet()).add(channel);
        channel.attr(ROOM_ID).set(roomId);
        log.info("连接加入房间: roomId={}, userId={}, 本机在线={}", roomId,
                channel.attr(USER_ID).get(), localCount(roomId));
    }

    /**
     * 连接退出房间，返回它所在的房间 ID（不在任何房间时返回 null）
     */
    public Long leave(Channel channel) {
        Long roomId = channel.attr(ROOM_ID).getAndSet(null);
        if (roomId == null) {
            return null;
        }
        Set<Channel> channels = roomChannels.get(roomId);
        if (channels != null) {
            channels.remove(channel);
            if (channels.isEmpty()) {
                roomChannels.remove(roomId, channels);
            }
        }
        log.info("连接退出房间: roomId={}, userId={}, 本机在线={}", roomId,
                channel.attr(USER_ID).get(), localCount(roomId));
        return roomId;
    }

    public int localCount(Long roomId) {
        Set<Channel> channels = roomChannels.get(roomId);
        return channels == null ? 0 : channels.size();
    }

    /**
     * 本机是否还有这个玩家的其它活连接
     * 用于「刷新页面后旧连接才断开」的场景：新连接已经登记，此时不能再把他标记成离线
     */
    public boolean hasUserChannel(Long roomId, String userId) {
        Set<Channel> channels = roomChannels.get(roomId);
        if (channels == null || userId == null) {
            return false;
        }
        for (Channel channel : channels) {
            if (userId.equals(channel.attr(USER_ID).get()) && channel.isActive()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把消息推给本机该房间的所有连接。写失败只记录日志，不能因为一个连接异常影响其他人
     */
    public void sendToRoom(Long roomId, String text) {
        Set<Channel> channels = roomChannels.get(roomId);
        if (channels == null || channels.isEmpty()) {
            return;
        }
        for (Channel channel : channels) {
            if (channel.isActive()) {
                channel.writeAndFlush(new TextWebSocketFrame(text));
            }
        }
    }

    public void sendToChannel(Channel channel, String text) {
        if (channel != null && channel.isActive()) {
            channel.writeAndFlush(new TextWebSocketFrame(text));
        }
    }
}
