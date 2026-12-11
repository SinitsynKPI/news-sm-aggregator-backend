package com.newsaggregator.controller;

import com.newsaggregator.controller.dto.Dtos.*;
import com.newsaggregator.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Публічні ендпоінти автентифікації. */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService auth;

    /** Реєстрація. */
    @PostMapping("/register") @ResponseStatus(HttpStatus.CREATED)
    public Message register(@Valid @RequestBody Register r) {
        auth.register(r);
        return new Message("Код надіслано на email");
    }
    /** Повторне надсилання OTP. */
    @PostMapping("/resend-otp")
    public Message resend(@Valid @RequestBody EmailOnly r) {
        auth.resend(r.email());
        return new Message("Якщо акаунт очікує підтвердження, код буде надіслано");
    }
    /** Підтвердження реєстрації. */
    @PostMapping("/verify-otp")
    public Tokens verify(@Valid @RequestBody VerifyOtp r) { return auth.verify(r); }
    /** Вхід. */
    @PostMapping("/login")
    public Tokens login(@Valid @RequestBody Login r) { return auth.login(r); }
    /** Оновлення токенів. */
    @PostMapping("/refresh")
    public Tokens refresh(@Valid @RequestBody Refresh r) { return auth.refresh(r.refreshToken()); }
}
