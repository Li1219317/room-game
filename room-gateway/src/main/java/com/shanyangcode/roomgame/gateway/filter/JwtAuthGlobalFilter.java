package com.shanyangcode.roomgame.gateway.filter;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 网关统一鉴权
 * 流程：先剔除外部伪造的 X-User-Id -> 白名单/预检直接放行 -> 校验 JWT -> 把 userId 写回 X-User-Id 转发给下游
 * 下游业务服务只信任 X-User-Id，不再自己解析 token，避免每个服务重复实现鉴权
 */
@Component
public class JwtAuthGlobalFilter implements GlobalFilter, Ordered {

    /** 内部传递用户身份的头，只有网关验签通过后才会写入 */
    public static final String USER_ID_HEADER = "X-User-Id";
    private static final String AUTH_HEADER = HttpHeaders.AUTHORIZATION;
    private static final String BEARER_PREFIX = "Bearer ";
    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    @Value("${jwt.secret-key}")
    private String secretKey;

    @Value("${gateway.auth.whitelist}")
    private List<String> whitelist;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();

        // 1. 先删掉外部传入的 X-User-Id，防止客户端自己伪造身份
        ServerHttpRequest.Builder builder = request.mutate()
                .headers(headers -> headers.remove(USER_ID_HEADER));

        // 2. 跨域预检与白名单接口（登录、WebSocket 握手、静态页）直接放行
        if (HttpMethod.OPTIONS.equals(request.getMethod()) || isWhiteListed(path)) {
            return chain.filter(exchange.mutate().request(builder.build()).build());
        }

        // 3. 取 token 验签
        String token = resolveToken(request);
        if (token == null) {
            return unauthorized(exchange, "缺少登录凭证");
        }
        try {
            String userId = parseUserId(token);
            if (userId == null || userId.isEmpty()) {
                return unauthorized(exchange, "登录凭证无效");
            }
            builder.header(USER_ID_HEADER, userId);
            return chain.filter(exchange.mutate().request(builder.build()).build());
        } catch (JwtException | IllegalArgumentException e) {
            return unauthorized(exchange, "登录凭证无效或已过期");
        }
    }

    private String resolveToken(ServerHttpRequest request) {
        String header = request.getHeaders().getFirst(AUTH_HEADER);
        if (header == null || header.trim().isEmpty()) {
            return null;
        }
        String token = header.trim();
        return token.startsWith(BEARER_PREFIX) ? token.substring(BEARER_PREFIX.length()).trim() : token;
    }

    private String parseUserId(String token) {
        SecretKey key = Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8));
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return claims.getSubject();
    }

    private boolean isWhiteListed(String path) {
        if (whitelist == null) {
            return false;
        }
        for (String pattern : whitelist) {
            if (PATH_MATCHER.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes = ("{\"code\":401,\"msg\":\"" + message + "\",\"data\":{}}")
                .getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = response.bufferFactory().wrap(bytes);
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return -1;
    }
}
