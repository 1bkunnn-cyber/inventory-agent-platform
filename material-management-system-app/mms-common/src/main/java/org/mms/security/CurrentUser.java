package org.mms.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import org.mms.pojo.entity.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;

@Component
public class CurrentUser {
    private final HttpServletRequest request;
    private final EntityManager db;
    private final JwtParser parser;

    public CurrentUser(HttpServletRequest request, EntityManager db, @Value("${jwt.secret}") String secret) {
        this.request = request;
        this.db = db;
        parser = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8))).build();
    }

    public User user() {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            try {
                var claims = parser.parseSignedClaims(header.substring(7).trim()).getPayload();
                if (claims.getExpiration() != null) {
                    User user = db.find(User.class, Long.valueOf(claims.getSubject()));
                    if (user != null) return user;
                }
            } catch (JwtException | IllegalArgumentException invalid) {
                // Never fall back to client-supplied identity headers.
            }
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请重新登录");
    }

    public Long id() { return user().getId(); }
    public boolean manager() { return "MANAGER".equals(user().getRole()); }

    public boolean has(String key) {
        return manager() || !db.createQuery(
                "select p.id from Permission p where p.userId = :id and p.permissionKey = :key", Long.class)
                .setParameter("id", id()).setParameter("key", key).setMaxResults(1).getResultList().isEmpty();
    }

    public void require(String key) { check(has(key)); }

    public void check(boolean allowed) {
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权限");
    }
}
