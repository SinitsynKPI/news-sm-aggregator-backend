package com.newsaggregator.domain.entity;

import jakarta.persistence.*;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.*;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;

/**
 * Персональні налаштування стрічки («Feed Tuning»).
 *
 * <p>Рядок створюється лише після першого збереження налаштувань; поки його немає, стрічка
 * використовує системні значення з {@code app.*}. Скидання налаштувань видаляє рядок.
 * Пріоритет окремих джерел зберігається в {@link UserSubscription#getBoost()}.
 *
 * <p>Нові колонки мають {@code default} у DDL, щоб {@code ddl-auto: update} міг додати їх
 * до таблиці з уже наявними рядками.
 */
@Entity @Table(name = "user_feed_preferences")
@Getter @Setter @NoArgsConstructor
public class UserFeedPreferences {
    /** Первинний ключ. */
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** Власник налаштувань. */
    @OneToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "user_id", unique = true)
    private User user;
    /** Поріг схожості (0..1); діє лише разом із {@link #useCustomSimilarity}. */
    @Column(nullable = false)
    private double similarityThreshold = 0.65;
    /** Часове вікно стрічки в годинах (зарезервовано; період обирається параметром {@code hoursAgo}). */
    @Column(nullable = false)
    private int timeWindowHours = 48;

    /** Гравітація {@code G} у {@code RankingService}: більше значення — швидше «старіння» новин. */
    @Column(nullable = false, columnDefinition = "double precision not null default 1.5")
    private double gravity = 1.5;
    /** Вага підтвердження {@code α}: підсилення новин, які опублікували кілька джерел. */
    @Column(nullable = false, columnDefinition = "double precision not null default 0.35")
    private double clusterWeight = 0.35;
    /** Різноманітність джерел (0..1): штраф за повторні матеріали одного джерела у верхній частині стрічки. */
    @Column(nullable = false, columnDefinition = "double precision not null default 0")
    private double sourceDiversity = 0;
    /** Множник для новин, що містять улюблені ключові слова. */
    @Column(nullable = false, columnDefinition = "double precision not null default 1.5")
    private double keywordBoost = 1.5;
    /** Чи застосовувати власний {@link #similarityThreshold} замість системних кластерів. */
    @Column(nullable = false, columnDefinition = "boolean not null default false")
    private boolean useCustomSimilarity = false;
    /** Показувати лише матеріали мовами з {@link #preferredLanguages}. */
    @Column(nullable = false, columnDefinition = "boolean not null default false")
    private boolean strictLanguages = false;

    /** Бажані мови (uk, en); порожньо — без мовних уподобань. */
    @ElementCollection(fetch = FetchType.EAGER) @Fetch(FetchMode.SUBSELECT)
    @CollectionTable(name = "user_feed_pref_languages", joinColumns = @JoinColumn(name = "preferences_id"))
    @Column(name = "language", length = 8)
    private Set<String> preferredLanguages = new LinkedHashSet<>();
    /** Ключові слова, що підвищують рейтинг. */
    @ElementCollection(fetch = FetchType.EAGER) @Fetch(FetchMode.SUBSELECT)
    @CollectionTable(name = "user_feed_pref_boost_keywords", joinColumns = @JoinColumn(name = "preferences_id"))
    @OrderColumn(name = "idx") @Column(name = "keyword", length = 40)
    private List<String> boostKeywords = new ArrayList<>();
    /** Ключові слова, за якими новини приховуються. */
    @ElementCollection(fetch = FetchType.EAGER) @Fetch(FetchMode.SUBSELECT)
    @CollectionTable(name = "user_feed_pref_muted_keywords", joinColumns = @JoinColumn(name = "preferences_id"))
    @OrderColumn(name = "idx") @Column(name = "keyword", length = 40)
    private List<String> mutedKeywords = new ArrayList<>();
}
