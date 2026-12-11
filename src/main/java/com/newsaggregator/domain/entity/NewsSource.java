package com.newsaggregator.domain.entity;

import com.newsaggregator.domain.enums.*;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

/** Публічна сторінка соцмережі, з якої збираються новини. */
@Entity @Table(name = "news_sources")
@Getter @Setter @NoArgsConstructor
public class NewsSource {
    /** Первинний ключ. */
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** Унікальна адреса сторінки. */
    @Column(nullable = false, unique = true, length = 2048)
    private String url;
    /** Назва джерела. */
    @Column(nullable = false)
    private String title;
    /** Глобальна іконка за замовчуванням: http(s)-посилання або data:image/…;base64. Може бути null. */
    @Column(columnDefinition = "text")
    private String iconUrl;
    /** Соціальна платформа. */
    @Column(nullable = false)
    private String platform;
    /** Доступність джерела. */
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private SourceStatus status = SourceStatus.ACTIVE;
    /** Час останнього парсингу. */
    private Instant lastParsedAt;
    /** Загальна кількість невдалих спроб парсингу за весь час. */
    @Column(nullable = false, columnDefinition = "bigint default 0")
    private long parseErrorCount;
    /** Опис останньої помилки. */
    @Column(columnDefinition = "text")
    private String errorMessage;
}
