package com.newsaggregator.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/** Мок для локальної розробки: пише OTP у лог. Не для продакшену. */
@Slf4j
@Service
@ConditionalOnProperty(name = "app.mail.mock", havingValue = "true")
public class LogEmailService implements EmailService {
    @Override
    public void sendOtp(String email, String code) {
        log.info("[MOCK MAIL] OTP для {}: {}", email, code);
    }
}
