package com.shanyangcode.roomgame.realtime.websocket;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.shanyangcode.roomgame.realtime.broadcast.RoomBroadcastPublisher;
import com.shanyangcode.roomgame.realtime.broadcast.RoomSubscriptionManager;
import com.shanyangcode.roomgame.realtime.entity.RoomEvent;
import com.shanyangcode.roomgame.realtime.entity.RoomMember;
import com.shanyangcode.roomgame.realtime.event.RoomEventService;
import com.shanyangcode.roomgame.realtime.manage.RoomChannelManager;
import com.shanyangcode.roomgame.realtime.mapper.RoomMemberMapper;
import com.shanyangcode.roomgame.realtime.protocol.Msg;
import com.shanyangcode.roomgame.realtime.protocol.WsType;
import com.shanyangcode.roomgame.realtime.state.RoomSnapshot;
import com.shanyangcode.roomgame.realtime.state.RoomStateService;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.timeout.IdleState;
import io.netty.handler.timeout.IdleStateEvent;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

/**
 * 房间业务处理：JOIN / MOVE / SYNC / PING / LEAVE
 *
 * 服务端权威原则：客户端只上报「我想下在哪」，是否轮到你、位置是否被占、是否五连，全部由服务端判定
 */
@Slf4j
@ChannelHandler.Sharable
public class RoomInboundHandler extends SimpleChannelInboundHandler<TextWebSocketFrame> {

    private static final String TYPE = "type";
    private static final String DATA = "data";

    private final RoomChannelManager channelManager;
    private final RoomStateService stateService;
    private final RoomSubscriptionManager subscriptionManager;
    private final RoomBroadcastPublisher broadcastPublisher;
    private final RoomEventService eventService;
    private final RoomMemberMapper roomMemberMapper;

    public RoomInboundHandler(RoomChannelManager channelManager,
                              RoomStateService stateService,
                              RoomSubscriptionManager subscriptionManager,
                              RoomBroadcastPublisher broadcastPublisher,
                              RoomEventService eventService,
                              RoomMemberMapper roomMemberMapper) {
        this.channelManager = channelManager;
        this.stateService = stateService;
        this.subscriptionManager = subscriptionManager;
        this.broadcastPublisher = broadcastPublisher;
        this.eventService = eventService;
        this.roomMemberMapper = roomMemberMapper;
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, TextWebSocketFrame frame) {
        JSONObject message;
        try {
            message = JSONUtil.parseObj(frame.text());
        } catch (Exception e) {
            channelManager.sendToChannel(ctx.channel(), Msg.error("消息格式不是合法 JSON"));
            return;
        }
        String type = message.getStr(TYPE);
        JSONObject data = message.getJSONObject(DATA);
        if (type == null) {
            channelManager.sendToChannel(ctx.channel(), Msg.error("缺少 type 字段"));
            return;
        }
        switch (type) {
            case WsType.JOIN:
                handleJoin(ctx, data);
                break;
            case WsType.MOVE:
                handleMove(ctx, data);
                break;
            case WsType.SYNC:
                handleSync(ctx, data);
                break;
            case WsType.PING:
                channelManager.sendToChannel(ctx.channel(), Msg.of(WsType.PONG, new JSONObject()));
                break;
            case WsType.LEAVE:
                ctx.close();
                break;
            default:
                channelManager.sendToChannel(ctx.channel(), Msg.error("不支持的消息类型: " + type));
        }
    }

    /**
     * 进入房间：校验座位 -> 初始化/读取状态 -> 登记连接 -> 订阅频道 -> 下发快照
     */
    private void handleJoin(ChannelHandlerContext ctx, JSONObject data) {
        String userId = ctx.channel().attr(RoomChannelManager.USER_ID).get();
        Long roomId = data == null ? null : data.getLong("roomId");
        if (roomId == null) {
            channelManager.sendToChannel(ctx.channel(), Msg.error("缺少 roomId"));
            return;
        }

        List<RoomMember> members = roomMemberMapper.selectList(Wrappers.<RoomMember>lambdaQuery()
                .eq(RoomMember::getRoomId, roomId)
                .orderByAsc(RoomMember::getSeat));
        boolean seated = false;
        for (RoomMember member : members) {
            if (String.valueOf(member.getUserId()).equals(userId)) {
                seated = true;
                break;
            }
        }
        if (!seated) {
            channelManager.sendToChannel(ctx.channel(), Msg.error("你不在这个房间里，请先通过接口加入房间"));
            return;
        }

        // 首次进入时用 MySQL 的座位信息初始化 Redis 状态，之后所有读写都只走 Redis
        RoomSnapshot snapshot = stateService.ensureState(roomId, members);
        channelManager.join(roomId, ctx.channel());
        subscriptionManager.subscribe(roomId);

        // 先把快照单发给本人：断线重连时靠它一次性恢复整盘棋
        channelManager.sendToChannel(ctx.channel(), Msg.of(WsType.JOINED, snapshot));

        boolean justStarted = stateService.markOnline(roomId, userId);
        RoomSnapshot latest = stateService.snapshot(roomId);
        if (latest == null) {
            return;
        }
        if (justStarted) {
            broadcastPublisher.publish(roomId, Msg.of(WsType.GAME_START, latest));
        } else {
            broadcastPublisher.publish(roomId, Msg.of(WsType.PRESENCE, presence(userId, true, latest)));
        }
    }

    /**
     * 落子：原子校验 + 原子写入 + 广播。失败原因直接回给本人，不广播
     */
    private void handleMove(ChannelHandlerContext ctx, JSONObject data) {
        String userId = ctx.channel().attr(RoomChannelManager.USER_ID).get();
        Long roomId = ctx.channel().attr(RoomChannelManager.ROOM_ID).get();
        if (roomId == null) {
            channelManager.sendToChannel(ctx.channel(), Msg.error("请先进入房间"));
            return;
        }
        Integer x = data == null ? null : data.getInt("x");
        Integer y = data == null ? null : data.getInt("y");
        if (x == null || y == null || !RoomStateService.validPosition(x, y)) {
            channelManager.sendToChannel(ctx.channel(), Msg.error("坐标不合法"));
            return;
        }

        RoomSnapshot snapshot = stateService.snapshot(roomId);
        if (snapshot == null) {
            channelManager.sendToChannel(ctx.channel(), Msg.error("房间状态不存在，请重新进入房间"));
            return;
        }
        String color = snapshot.colorOf(userId);
        if ("0".equals(color)) {
            channelManager.sendToChannel(ctx.channel(), Msg.error("你不是本局玩家"));
            return;
        }

        String nextUserId = snapshot.opponentOf(userId);
        int position = RoomStateService.position(x, y);
        long[] result = stateService.tryMove(roomId, userId, color, position, nextUserId);
        long code = result[0];
        if (code == -1) {
            channelManager.sendToChannel(ctx.channel(), Msg.error("对局未开始或已结束"));
            return;
        }
        if (code == -2) {
            channelManager.sendToChannel(ctx.channel(), Msg.error("还没轮到你落子"));
            return;
        }
        if (code == -3) {
            channelManager.sendToChannel(ctx.channel(), Msg.error("这个位置已经有棋子了"));
            return;
        }

        int seq = (int) code;
        boolean win = result[1] == 1;

        JSONObject payload = new JSONObject();
        payload.set("seq", seq);
        payload.set("x", x);
        payload.set("y", y);
        payload.set("color", color);
        payload.set("userId", userId);
        payload.set("win", win ? 1 : 0);
        payload.set("status", win ? RoomStateService.STATUS_FINISHED : RoomStateService.STATUS_PLAYING);
        payload.set("winner", win ? userId : "");
        payload.set("nextTurnUserId", win ? "" : nextUserId);
        payload.set("lastMove", position);

        // 先落日志再广播：即使广播失败，重连时还能通过 SYNC 补到这一手
        eventService.append(roomId, seq, WsType.MOVE_EVENT, Long.valueOf(userId), payload.toString());
        broadcastPublisher.publish(roomId, Msg.of(WsType.MOVE_EVENT, payload));
        log.info("落子成功: roomId={}, userId={}, x={}, y={}, seq={}, win={}", roomId, userId, x, y, seq, win);
    }

    /**
     * 断线补帧：客户端带上自己收到的最大 seq，服务端回放之后的事件
     * 快照能恢复棋盘，事件日志能恢复「发生过什么」，两者配合覆盖断线场景
     */
    private void handleSync(ChannelHandlerContext ctx, JSONObject data) {
        Long roomId = ctx.channel().attr(RoomChannelManager.ROOM_ID).get();
        if (roomId == null) {
            channelManager.sendToChannel(ctx.channel(), Msg.error("请先进入房间"));
            return;
        }
        Integer since = data == null ? null : data.getInt("sinceSeq");
        int sinceSeq = since == null ? 0 : since;
        List<RoomEvent> events = eventService.listAfter(roomId, sinceSeq);

        JSONArray array = new JSONArray();
        for (RoomEvent event : events) {
            JSONObject item = new JSONObject();
            item.set("seq", event.getSeq());
            item.set("type", event.getType());
            item.set("userId", event.getUserId() == null ? "" : String.valueOf(event.getUserId()));
            item.set("payload", event.getPayload());
            array.add(item);
        }
        JSONObject result = new JSONObject();
        result.set("events", array);
        result.set("snapshot", stateService.snapshot(roomId));
        channelManager.sendToChannel(ctx.channel(), Msg.of(WsType.EVENTS, result));
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        cleanup(ctx.channel());
        super.channelInactive(ctx);
    }

    @Override
    public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
        if (evt instanceof IdleStateEvent) {
            IdleStateEvent event = (IdleStateEvent) evt;
            if (event.state() == IdleState.READER_IDLE) {
                log.info("连接读空闲超时，主动断开: userId={}", ctx.channel().attr(RoomChannelManager.USER_ID).get());
                ctx.close();
                return;
            }
        }
        super.userEventTriggered(ctx, evt);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        log.error("连接处理异常，关闭连接: userId={}", ctx.channel().attr(RoomChannelManager.USER_ID).get(), cause);
        ctx.close();
    }

    /**
     * 断开清理：内存连接表 -> 频道订阅 -> Redis 在线集合，顺序不能乱
     * 先摘掉本机连接，避免广播时往一个正在关闭的连接写数据
     */
    private void cleanup(Channel channel) {
        String userId = channel.attr(RoomChannelManager.USER_ID).get();
        Long roomId = channelManager.leave(channel);
        if (roomId == null) {
            return;
        }
        subscriptionManager.unsubscribeIfIdle(roomId, channelManager);
        if (userId == null) {
            return;
        }
        // 本机还有同一玩家的其它连接（例如刷新页面，新连接已登记、旧连接才断）时不判离线
        if (channelManager.hasUserChannel(roomId, userId)) {
            return;
        }
        stateService.markOffline(roomId, userId);
        RoomSnapshot snapshot = stateService.snapshot(roomId);
        if (snapshot != null) {
            broadcastPublisher.publish(roomId, Msg.of(WsType.PRESENCE, presence(userId, false, snapshot)));
        }
    }

    private JSONObject presence(String userId, boolean online, RoomSnapshot snapshot) {
        JSONObject data = new JSONObject();
        data.set("userId", userId);
        data.set("online", online);
        data.set("onlineUserIds", snapshot.getOnlineUserIds());
        return data;
    }
}
