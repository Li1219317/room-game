package com.shanyangcode.roomgame.realtime.websocket;

import com.alibaba.cloud.nacos.NacosDiscoveryProperties;
import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.pojo.Instance;
import com.shanyangcode.roomgame.realtime.broadcast.RoomBroadcastPublisher;
import com.shanyangcode.roomgame.realtime.broadcast.RoomSubscriptionManager;
import com.shanyangcode.roomgame.realtime.event.RoomEventService;
import com.shanyangcode.roomgame.realtime.manage.RoomChannelManager;
import com.shanyangcode.roomgame.realtime.mapper.RoomMemberMapper;
import com.shanyangcode.roomgame.realtime.state.RoomStateService;
import com.shanyangcode.roomgame.realtime.util.JwtUtil;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import io.netty.handler.stream.ChunkedWriteHandler;
import io.netty.handler.timeout.IdleStateHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.commons.util.InetUtils;
import org.springframework.cloud.commons.util.InetUtilsProperties;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.net.InetAddress;
import java.util.HashMap;
import java.util.Map;

/**
 * Netty WebSocket 服务端
 *
 * Netty 不是 Spring 的 Web 容器，不会触发 Nacos 自动注册，所以这里手动注册一个独立的服务名 room-realtime-ws，
 * 网关用 lb:ws://room-realtime-ws 把握手请求转发过来。服务名必须与网关配置大小写完全一致。
 */
@Slf4j
@Component
public class NettyServer {

    private static final String SERVICE_NAME_DEFAULT = "room-realtime-ws";

    @Resource
    private NacosDiscoveryProperties nacosDiscoveryProperties;

    @Resource
    private JwtUtil jwtUtil;

    @Resource
    private RoomChannelManager channelManager;

    @Resource
    private RoomStateService stateService;

    @Resource
    private RoomSubscriptionManager subscriptionManager;

    @Resource
    private RoomBroadcastPublisher broadcastPublisher;

    @Resource
    private RoomEventService eventService;

    @Resource
    private RoomMemberMapper roomMemberMapper;

    @Value("${netty.port:8087}")
    private int nettyPort;

    @Value("${netty.service-name:" + SERVICE_NAME_DEFAULT + "}")
    private String nettyServiceName;

    private final EventLoopGroup bossGroup = new NioEventLoopGroup(1);
    private final EventLoopGroup workerGroup = new NioEventLoopGroup();

    private NamingService namingService;
    private Instance nacosInstance;

    @PostConstruct
    public void start() {
        try {
            // 业务 Handler 只创建一份（@Sharable），所有连接共享
            RoomInboundHandler inboundHandler = new RoomInboundHandler(
                    channelManager, stateService, subscriptionManager,
                    broadcastPublisher, eventService, roomMemberMapper);

            ServerBootstrap bootstrap = new ServerBootstrap();
            bootstrap.group(bossGroup, workerGroup)
                    .channel(NioServerSocketChannel.class)
                    .option(ChannelOption.SO_BACKLOG, 128)
                    .childOption(ChannelOption.SO_KEEPALIVE, true)
                    .childHandler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel ch) {
                            ChannelPipeline pipeline = ch.pipeline();
                            // 读空闲 5 分钟断开：既清理僵尸连接，也比 TCP 默认保活更快发现掉线
                            pipeline.addLast(new IdleStateHandler(5 * 60, 0, 0));
                            pipeline.addLast(new HttpServerCodec());
                            pipeline.addLast(new ChunkedWriteHandler());
                            pipeline.addLast(new HttpObjectAggregator(8192));
                            // 握手阶段验 token，通过后身份写入 Channel attr
                            pipeline.addLast(new TokenValidateHandler(jwtUtil));
                            // checkStartsWith=true：网关转发过来的 /api/v1/ws 也能完成握手
                            pipeline.addLast(new WebSocketServerProtocolHandler("/", null, false, 65536, false, true));
                            pipeline.addLast(inboundHandler);
                        }
                    });

            ChannelFuture future = bootstrap.bind(nettyPort).sync();
            log.info("Netty WebSocket 服务启动成功，端口: {}", nettyPort);
            // 注意：不要在这里 closeFuture().sync()，否则会阻塞 Spring 主线程导致应用起不来
            if (!future.isSuccess()) {
                log.error("Netty 绑定端口失败: {}", nettyPort);
            }

            registerToNacos();
        } catch (InterruptedException e) {
            log.error("Netty 服务启动被中断", e);
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 手动注册 WebSocket 实例到 Nacos，附带 protocol=websocket 元数据方便网关区分
     */
    private void registerToNacos() {
        try {
            namingService = NacosFactory.createNamingService(nacosDiscoveryProperties.getNacosProperties());

            nacosInstance = new Instance();
            nacosInstance.setIp(resolveLocalIp());
            nacosInstance.setPort(nettyPort);
            nacosInstance.setWeight(1.0);
            nacosInstance.setEnabled(true);
            nacosInstance.setHealthy(true);

            Map<String, String> metadata = new HashMap<>();
            metadata.put("protocol", "websocket");
            nacosInstance.setMetadata(metadata);

            namingService.registerInstance(nettyServiceName, nacosDiscoveryProperties.getGroup(), nacosInstance);
            log.info("Netty 服务已注册到 Nacos: {} {}:{}", nettyServiceName, nacosInstance.getIp(), nettyPort);
        } catch (Exception e) {
            // 注册失败不影响已建立的连接，只记录错误
            log.error("Netty 服务注册到 Nacos 失败", e);
        }
    }

    /**
     * 优先用配置文件里的 IP，否则取第一个非回环地址（多网卡时建议显式配置）
     */
    private String resolveLocalIp() {
        String configuredIp = nacosDiscoveryProperties.getIp();
        if (configuredIp != null && !configuredIp.isEmpty()) {
            return configuredIp;
        }
        InetAddress address = new InetUtils(new InetUtilsProperties()).findFirstNonLoopbackAddress();
        return address != null ? address.getHostAddress() : "127.0.0.1";
    }

    @PreDestroy
    public void destroy() {
        try {
            if (namingService != null && nacosInstance != null) {
                namingService.deregisterInstance(nettyServiceName, nacosDiscoveryProperties.getGroup(), nacosInstance);
                namingService.shutDown();
                log.info("Netty 服务已从 Nacos 注销: {}", nettyServiceName);
            }
        } catch (Exception e) {
            log.error("Netty 服务从 Nacos 注销失败", e);
        }
        bossGroup.shutdownGracefully();
        workerGroup.shutdownGracefully();
        log.info("Netty 服务端已关闭");
    }
}
