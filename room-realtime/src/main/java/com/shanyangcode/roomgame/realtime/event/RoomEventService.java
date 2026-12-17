package com.shanyangcode.roomgame.realtime.event;

import cn.hutool.core.lang.Snowflake;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.shanyangcode.roomgame.realtime.entity.RoomEvent;
import com.shanyangcode.roomgame.realtime.mapper.RoomEventMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.Date;
import java.util.List;

/**
 * 事件日志：只追加。写失败不能影响对局（权威状态已经在 Redis 里），所以这里吞掉异常只打日志
 */
@Slf4j
@Service
public class RoomEventService {

    private static final int REPLAY_LIMIT = 100;

    @Resource
    private RoomEventMapper roomEventMapper;

    @Resource
    private Snowflake snowflake;

    public void append(Long roomId, int seq, String type, Long userId, String payload) {
        try {
            RoomEvent event = new RoomEvent();
            event.setId(snowflake.nextId());
            event.setRoomId(roomId);
            event.setSeq(seq);
            event.setType(type);
            event.setUserId(userId);
            event.setPayload(payload);
            event.setCreateTime(new Date());
            roomEventMapper.insert(event);
        } catch (Exception e) {
            log.error("对局事件落库失败: roomId={}, seq={}, type={}", roomId, seq, type, e);
        }
    }

    public List<RoomEvent> listAfter(Long roomId, int sinceSeq) {
        return roomEventMapper.selectList(Wrappers.<RoomEvent>lambdaQuery()
                .eq(RoomEvent::getRoomId, roomId)
                .gt(RoomEvent::getSeq, sinceSeq)
                .orderByAsc(RoomEvent::getSeq)
                .last("LIMIT " + REPLAY_LIMIT));
    }
}
