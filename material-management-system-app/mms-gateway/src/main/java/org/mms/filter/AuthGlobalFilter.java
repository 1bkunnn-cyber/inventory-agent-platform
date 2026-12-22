package org.mms.filter;

import io.jsonwebtoken.Claims;
import org.mms.security.JwtService;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

@Component
public class AuthGlobalFilter implements GlobalFilter, Ordered {

    private final JwtService jwtService;

    public AuthGlobalFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        exchange = exchange.mutate().request(exchange.getRequest().mutate().headers(headers -> {
            headers.remove("X-User-Id");
            headers.remove("X-User-Role");
        }).build()).build();
        String path = exchange.getRequest().getURI().getPath();
        HttpMethod method = exchange.getRequest().getMethod();

        if (HttpMethod.OPTIONS.equals(method)) {
            return chain.filter(exchange);
        }

        if (isWhitelisted(path, method)) {
            return chain.filter(exchange);
        }

        String authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return writeJson(exchange, HttpStatus.UNAUTHORIZED, 401, "未登录");
        }

        Claims claims;
        try {
            claims = jwtService.parseClaims(authHeader.substring("Bearer ".length()).trim());
        } catch (Exception e) {
            return writeJson(exchange, HttpStatus.UNAUTHORIZED, 401, "登录已失效");
        }

        String userId = claims.getSubject();
        String role = claims.get("role", String.class);
        if (claims.getExpiration() == null || userId == null || role == null) {
            return writeJson(exchange, HttpStatus.UNAUTHORIZED, 401, "登录已失效");
        }

        if (isManagerOnly(path, method) && !"MANAGER".equals(role)) {
            return writeJson(exchange, HttpStatus.FORBIDDEN, 403, "无权限");
        }

        ServerWebExchange mutated = exchange.mutate()
                .request(exchange.getRequest().mutate()
                        .header("X-User-Id", userId)
                        .header("X-User-Role", role)
                        .build())
                .build();

        return chain.filter(mutated);
    }

    @Override
    public int getOrder() {
        return -100;
    }

    private boolean isWhitelisted(String path, HttpMethod method) {
        if (HttpMethod.POST.equals(method)
                && ("/api/users/login".equals(path) || "/api/users/register".equals(path))) {
            return true;
        }

        if (HttpMethod.GET.equals(method)
                && ("/api/announcements".equals(path)
                || path.startsWith("/api/announcements/")
                || "/api/news".equals(path)
                || path.startsWith("/api/news/")
                || "/api/news/search".equals(path)
                || path.startsWith("/api/file/"))) {
            return true;
        }

        return false;
    }

    private boolean isManagerOnly(String path, HttpMethod method) {
        if (HttpMethod.PUT.equals(method) && "/api/permissions".equals(path)) {
            return true;
        }

        return false;
    }

    private Mono<Void> writeJson(ServerWebExchange exchange, HttpStatus httpStatus, int code, String message) {
        exchange.getResponse().setStatusCode(httpStatus);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes = String.format("{\"code\":%d,\"message\":\"%s\",\"data\":null}", code, message)
                .getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }
}