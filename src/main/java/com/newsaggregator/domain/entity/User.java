package com.newsaggregator.domain.entity;

import com.newsaggregator.domain.enums.*;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

/** Зареєстрований користувач системи. */
@Entity @Table(name = "users")
@Getter @Setter @NoArgsConstructor
public class User {
    /** Первинний ключ. */
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** Унікальна електронна пошта (логін). */
    @Column(nullable = false, unique = true)
    private String email;
    /** BCrypt-хеш пароля. */
    @Column(nullable = false)
    private String passwordHash;
    /** Повне ім'я. */
    private String fullName;
    /** Коротка інформація про себе. */
    @Column(length = 1000)
    private String bio;
    /** Роль доступу. */
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private Role role = Role.USER;
    /** Стан облікового запису. */
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private UserStatus status = UserStatus.INACTIVE;
    /** Одноразовий код підтвердження. */
    private String otpCode;
    /** Час завершення дії OTP. */
    private Instant otpExpiration;
    /** Невдалі спроби введення OTP. */
    @Column(nullable = false, columnDefinition = "integer default 0")
    private int otpAttempts;
    /** Версія токенів: збільшення відкликає всі видані JWT. */
    @Column(nullable = false, columnDefinition = "integer default 0")
    private int tokenVersion;
    /** Час реєстрації. */
    @CreationTimestamp @Column(updatable = false)
    private Instant createdAt;
}
