package com.newsaggregator.service;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/** Реальне надсилання через SMTP. */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.mail.mock", havingValue = "false")
public class SmtpEmailService implements EmailService {
    private final JavaMailSender sender;
    @Value("${spring.mail.username}")
    private String from;

    @Override
    public void sendOtp(String email, String code) {
        SimpleMailMessage m = new SimpleMailMessage();
        m.setFrom(from);
        m.setTo(email);
        m.setSubject("Код підтвердження");
        m.setText("Ваш код: " + code);
        sender.send(m);
    }
}
