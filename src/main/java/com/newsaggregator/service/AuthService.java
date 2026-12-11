package com.newsaggregator.service;

import com.newsaggregator.config.AppProperties;
import com.newsaggregator.controller.dto.Dtos.*;
import com.newsaggregator.domain.entity.User;
import com.newsaggregator.domain.enums.UserStatus;
import com.newsaggregator.exception.ApiException;
import com.newsaggregator.repository.jpa.UserRepository;
import com.newsaggregator.security.JwtService;
import io.jsonwebtoken.*;
import java.security.SecureRandom;
import java.time.*;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Реєстрація, OTP, вхід та оновлення токенів. */
@Service
@RequiredArgsConstructor
@Transactional(noRollbackFor = ApiException.class)  // щоб лічильник спроб зберігався
public class AuthService {
    private static final int MAX_ATTEMPTS = 5;
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final EmailService email;
    private final JwtService jwt;
    private final AppProperties props;
    private final SecureRandom random = new SecureRandom();

    /** Створює неактивного користувача та надсилає OTP. */
    public void register(Register r) {
        String address = normalize(r.email());
        if (users.findByEmail(address).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "Email вже зареєстровано");
        }
        User u = new User();
        u.setEmail(address);
        u.setPasswordHash(encoder.encode(r.password()));
        u.setFullName(r.fullName());
        sendCode(u);
    }

    /** Повторно надсилає код (не частіше ніж раз на хвилину), не розкриваючи наявність акаунта. */
    public void resend(String address) {
        users.findForUpdate(normalize(address))
                .filter(u -> u.getStatus() == UserStatus.INACTIVE)
                .filter(u -> u.getOtpExpiration() == null || Instant.now().isAfter(
                        u.getOtpExpiration().minus(props.otp().expiration()).plusSeconds(60)))
                .ifPresent(this::sendCode);
    }

    /** Активує акаунт за правильним кодом. */
    public Tokens verify(VerifyOtp r) {
        User u = users.findForUpdate(normalize(r.email())).orElseThrow(this::badCode);
        if (u.getStatus() != UserStatus.INACTIVE || u.getOtpCode() == null
                || Instant.now().isAfter(u.getOtpExpiration()) || u.getOtpAttempts() >= MAX_ATTEMPTS) {
            throw badCode();
        }
        if (!encoder.matches(r.code(), u.getOtpCode())) {
            u.setOtpAttempts(u.getOtpAttempts() + 1);
            throw badCode();
        }
        u.setStatus(UserStatus.ACTIVE);
        u.setOtpCode(null);
        u.setOtpExpiration(null);
        return jwt.issue(u);
    }

    /** Вхід за email і паролем. */
    public Tokens login(Login r) {
        User u = users.findByEmail(normalize(r.email()))
                .filter(x -> encoder.matches(r.password(), x.getPasswordHash()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Невірний email або пароль"));
        requireActive(u);
        return jwt.issue(u);
    }

    /** Видає нову пару за дійсним refresh-токеном. */
    public Tokens refresh(String token) {
        ApiException invalid = new ApiException(HttpStatus.UNAUTHORIZED, "Недійсний refresh-токен");
        try {
            Claims c = jwt.parse(token, "refresh");
            User u = users.findById(Long.valueOf(c.getSubject()))
                    .filter(x -> c.get("ver", Integer.class) == x.getTokenVersion())
                    .orElseThrow(() -> invalid);
            requireActive(u);
            return jwt.issue(u);
        } catch (JwtException | IllegalArgumentException e) {
            throw invalid;
        }
    }

    private void sendCode(User u) {
        String code = "%06d".formatted(random.nextInt(1_000_000));
        u.setOtpCode(encoder.encode(code));
        u.setOtpExpiration(Instant.now().plus(props.otp().expiration()));
        u.setOtpAttempts(0);
        users.save(u);
        email.sendOtp(u.getEmail(), code);
    }

    private void requireActive(User u) {
        if (u.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Акаунт неактивний або заблокований");
        }
    }

    private ApiException badCode() {
        return new ApiException(HttpStatus.BAD_REQUEST, "Недійсний або прострочений код");
    }

    private static String normalize(String s) { return s.trim().toLowerCase(Locale.ROOT); }
}
