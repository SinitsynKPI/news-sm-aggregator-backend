package com.newsaggregator.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Типізовані параметри застосунку (префікс {@code app}). */
@ConfigurationProperties("app")
public record AppProperties(Jaccard jaccard, @DefaultValue TimeDecay timeDecay, Jwt jwt, Otp otp, @DefaultValue Nlp nlp) {
    /** Дедуплікація: поріг Жаккара, вікно пошуку кандидатів і коефіцієнт «повнішого» тексту. */
    public record Jaccard(double threshold,
                          @DefaultValue("48h") Duration window,
                          @DefaultValue("1.25") double fullerTextRatio) {}
    /**
     * Параметри моделі часового затухання рейтингу (див. {@code RankingService}).
     *
     * @param gravity       {@code G} — швидкість втрати пріоритету з часом; більше значення — швидше затухання
     * @param clusterWeight {@code α} — вага підтвердження події дублікатами кластера; 0 вимикає цей доданок
     * @param activeWindow  вікно «активних» новин, рейтинг яких періодично перераховується
     */
    public record TimeDecay(@DefaultValue("1.5") double gravity,
                            @DefaultValue("0.35") double clusterWeight,
                            @DefaultValue("7d") Duration activeWindow) {}
    /** Секрет і строк дії JWT. */
    public record Jwt(String secret, Duration expiration, Duration refreshExpiration) {}
    /** Строк дії OTP-коду. */
    public record Otp(Duration expiration) {}
    /** Параметри обробки тексту: кількість слів у шинглі. */
    public record Nlp(@DefaultValue("2") int shingleSize) {}
}
