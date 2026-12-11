package com.newsaggregator.security;

import com.newsaggregator.config.AppProperties;
import com.newsaggregator.controller.dto.Dtos.Tokens;
import com.newsaggregator.domain.entity.User;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

/** Створення та перевірка JWT. */
@Service
public class JwtService {
    private final AppProperties.Jwt props;
    private final SecretKey key;

    public JwtService(AppProperties app) {
        props = app.jwt();
        key = Keys.hmacShaKeyFor(props.secret().getBytes(StandardCharsets.UTF_8));
    }

    /** Видає пару access + refresh. */
    public Tokens issue(User u) {
        return new Tokens(build(u, "access", props.expiration()), build(u, "refresh", props.refreshExpiration()));
    }

    private String build(User u, String type, Duration ttl) {
        Instant now = Instant.now();
        return Jwts.builder().subject(u.getId().toString())
                .claim("type", type).claim("ver", u.getTokenVersion())
                .issuedAt(Date.from(now)).expiration(Date.from(now.plus(ttl)))
                .signWith(key).compact();
    }

    /** Перевіряє підпис, строк дії й тип; кидає {@link JwtException}. */
    public Claims parse(String token, String type) {
        Claims c = Jwts.parser().verifyWith(key).require("type", type).build()
                .parseSignedClaims(token).getPayload();
        return c;
    }
}
