package com.shanyangcode.roomgame.realtime.websocket;

import com.shanyangcode.roomgame.realtime.manage.RoomChannelManager;
import com.shanyangcode.roomgame.realtime.util.JwtUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.QueryStringDecoder;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 握手阶段鉴权
 *
 * 为什么必须在握手阶段做：WebSocket 一旦完成 101 升级，后续都是帧，浏览器再也带不了请求头，
 * 所以身份只能在 HTTP Upgrade 这一次请求里确认。
 *
 * 为什么 token 放查询参数：浏览器原生 WebSocket 不支持自定义请求头，?token=xxx 是通用做法。
 */
@Slf4j
@ChannelHandler.Sharable
public class TokenValidateHandler extends ChannelInboundHandlerAdapter {

    private final JwtUtil jwtUtil;

    public TokenValidateHandler(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (!(msg instanceof FullHttpRequest)) {
            ctx.fireChannelRead(msg);
            return;
        }
        FullHttpRequest request = (FullHttpRequest) msg;
        String token = resolveToken(request.uri());
        if (token == null || token.isEmpty()) {
            reject(ctx, request, "缺少 token");
            return;
        }
        try {
            String userId = jwtUtil.parseUserId(token);
            if (userId == null || userId.isEmpty()) {
                reject(ctx, request, "登录凭证无效");
                return;
            }
            // 身份写入连接属性，后续所有业务 Handler 直接取，不再重复解析 token
            ctx.channel().attr(RoomChannelManager.USER_ID).set(userId);
            log.info("WebSocket 握手鉴权通过: userId={}, remote={}", userId, ctx.channel().remoteAddress());
            // 校验通过原样往下传：不要 release，后面的 WebSocketServerProtocolHandler 还要读它完成握手
            ctx.fireChannelRead(request);
        } catch (Exception e) {
            reject(ctx, request, "登录凭证无效或已过期");
        }
    }

    private String resolveToken(String uri) {
        QueryStringDecoder decoder = new QueryStringDecoder(uri);
        List<String> values = decoder.parameters().get("token");
        return values == null || values.isEmpty() ? null : values.get(0);
    }

    /**
     * 鉴权失败：返回 401 后立即关闭连接，避免半开连接占用资源
     */
    private void reject(ChannelHandlerContext ctx, FullHttpRequest request, String message) {
        log.warn("WebSocket 握手鉴权失败: {}, remote={}", message, ctx.channel().remoteAddress());
        request.release();
        String body = "{\"code\":401,\"msg\":\"" + message + "\",\"data\":{}}";
        FullHttpResponse response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1,
                HttpResponseStatus.UNAUTHORIZED, Unpooled.copiedBuffer(body, StandardCharsets.UTF_8));
        response.headers().set(HttpHeaderNames.CONTENT_TYPE, "application/json; charset=UTF-8");
        ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE);
    }
}
