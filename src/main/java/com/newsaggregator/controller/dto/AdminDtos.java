package com.newsaggregator.controller.dto;

import com.newsaggregator.domain.entity.User;
import java.time.Instant;
import jakarta.validation.constraints.NotBlank;

/** DTO панелі адміністратора без паролів, OTP та інших секретів облікового запису. */
public final class AdminDtos {
    private AdminDtos() {}

    public record ParserStatus(Long id, String title, String url, String platform,
                               String status, long parseErrorCount,
                               Instant lastUpdatedAt, String lastError) {}

    public record CrawlTriggerResult(int sourcesScheduled, Instant triggeredAt, String message) {}

    public record AdminUser(Long id, String email, String fullName,
                            String role, String status, Instant createdAt) {
        public static AdminUser of(User user) {
            return new AdminUser(user.getId(), user.getEmail(), user.getFullName(),
                    user.getRole().name(), user.getStatus().name(), user.getCreatedAt());
        }
    }

    /** status: ACTIVE, BLOCKED або DELETED (DELETED фізично видаляє акаунт). */
    public record UserStatusUpdate(@NotBlank String status) {}

    public record UserStatusResult(Long userId, String status, boolean deleted, String message) {}
}
