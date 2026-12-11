package com.newsaggregator.controller.dto;

import com.newsaggregator.domain.entity.User;
import jakarta.validation.constraints.*;

/** DTO автентифікації та профілю. */
public final class Dtos {
    private Dtos() {}
    private static final String PASSWORD = "^(?=.*\\p{L})(?=.*\\d).{8,72}$";
    private static final String PASSWORD_MSG = "8-72 символи, щонайменше одна літера та цифра";

    public record Register(@NotBlank @Email @Size(max = 254) String email,
                           @NotNull @Pattern(regexp = PASSWORD, message = PASSWORD_MSG) String password,
                           @Size(max = 100) String fullName) {}
    public record VerifyOtp(@NotBlank @Email String email, @NotNull @Pattern(regexp = "\\d{6}") String code) {}
    public record EmailOnly(@NotBlank @Email String email) {}
    public record Login(@NotBlank @Email String email, @NotBlank String password) {}
    public record Refresh(@NotBlank String refreshToken) {}
    public record UpdateProfile(@Size(max = 100) String fullName, @Size(max = 1000) String bio) {}
    public record ChangePassword(@NotBlank String currentPassword,
                                 @NotNull @Pattern(regexp = PASSWORD, message = PASSWORD_MSG) String newPassword) {}
    public record DeleteAccount(@NotBlank String password) {}
    public record Tokens(String accessToken, String refreshToken) {}
    public record Message(String message) {}
    /** Профіль без чутливих полів. */
    public record Profile(Long id, String email, String fullName, String bio, String role) {
        public static Profile of(User u) {
            return new Profile(u.getId(), u.getEmail(), u.getFullName(), u.getBio(), u.getRole().name());
        }
    }
}
