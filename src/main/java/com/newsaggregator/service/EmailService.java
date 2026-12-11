package com.newsaggregator.service;

/** Надсилання OTP-кодів. */
public interface EmailService {
    void sendOtp(String email, String code);
}
