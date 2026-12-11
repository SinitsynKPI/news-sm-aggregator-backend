package com.newsaggregator.domain.entity;

import com.newsaggregator.domain.enums.*;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

/** Підписка користувача на джерело. */
@Entity
@Table(name = "user_subscriptions", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "source_id"}))
@Getter @Setter @NoArgsConstructor
public class UserSubscription {
    /** Первинний ключ. */
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** Власник підписки. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "user_id")
    private User user;
    /** Джерело новин. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "source_id")
    private NewsSource source;
    /** Користувацька категорія. */
    @Column(length = 100)
    private String category;
    /** Особиста назва джерела; null — показувати глобальну {@code NewsSource.title}. */
    @Column(length = 255)
    private String customName;
    /** Особиста іконка: http(s)-посилання або data:image/…;base64; null — іконка джерела за замовчуванням. */
    @Column(columnDefinition = "text")
    private String iconUrl;
    /** Чи приховано джерело у стрічці. */
    @Column(name = "is_muted", nullable = false)
    private boolean isMuted;
    /** Особистий пріоритет джерела (0.5..2.0): множник рейтингу його новин; 1.0 — без змін. */
    @Column(nullable = false, columnDefinition = "double precision not null default 1.0")
    private double boost = 1.0;
}
