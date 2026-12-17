package com.shanyangcode.roomgame.realtime.broadcast;

import com.shanyangcode.roomgame.realtime.manage.RoomChannelManager;
import com.shanyangcode.roomgame.realtime.state.RoomKeys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按需订阅：本机第一个玩家进入房间时订阅该房间频道，最后一个玩家离开时取消订阅
 * 相比启动时订阅一堆固定频道，这样频道数量随「本机实际有人的房间」变化，不会浪费连接资源
 */
@Slf4j
@Component
public class RoomSubscriptionManager {

    private final Map<Long, ChannelTopic> topics = new ConcurrentHashMap<>();

    @Resource
    private RedisMessageListenerContainer listenerContainer;

    @Resource
    private RoomBroadcastSubscriber subscriber;

    public void subscribe(Long roomId) {
        topics.computeIfAbsent(roomId, id -> {
            ChannelTopic topic = new ChannelTopic(RoomKeys.channel(id));
            listenerContainer.addMessageListener(subscriber, topic);
            log.info("订阅房间频道: {}", topic.getTopic());
            return topic;
        });
    }

    public void unsubscribeIfIdle(Long roomId, RoomChannelManager channelManager) {
        if (channelManager.localCount(roomId) > 0) {
            return;
        }
        ChannelTopic topic = topics.remove(roomId);
        if (topic != null) {
            listenerContainer.removeMessageListener(subscriber, topic);
            log.info("取消订阅房间频道: {}", topic.getTopic());
        }
    }
}
