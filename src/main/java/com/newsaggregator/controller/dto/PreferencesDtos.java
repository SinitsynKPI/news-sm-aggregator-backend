package com.newsaggregator.controller.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

/** DTO персональних налаштувань стрічки («Feed Tuning»). */
public final class PreferencesDtos {
    private PreferencesDtos() {}

    /** Допустимі межі; дзеркалюються у фронтенді (constants/feedTuning.js). */
    public static final double GRAVITY_MIN = 0.5, GRAVITY_MAX = 3.0;
    public static final double CLUSTER_WEIGHT_MIN = 0.0, CLUSTER_WEIGHT_MAX = 1.5;
    public static final double DIVERSITY_MIN = 0.0, DIVERSITY_MAX = 1.0;
    public static final double KEYWORD_BOOST_MIN = 1.0, KEYWORD_BOOST_MAX = 3.0;
    public static final double SIMILARITY_MIN = 0.30, SIMILARITY_MAX = 0.95;
    public static final double SOURCE_BOOST_MIN = 0.5, SOURCE_BOOST_MAX = 2.0;
    public static final int MAX_KEYWORDS = 20, MAX_KEYWORD_LENGTH = 40;

    /** Пріоритет однієї підписки. */
    public record SourceBoost(Long sourceId, double boost) {}

    /** Набір налаштувань без прив'язки до джерел; використовується для {@code defaults}. */
    public record Settings(double gravity, double clusterWeight, double sourceDiversity, double keywordBoost,
                           boolean useCustomSimilarity, double similarityThreshold, boolean strictLanguages,
                           List<String> preferredLanguages, List<String> boostKeywords, List<String> mutedKeywords) {}

    /** Відповідь GET/PUT/DELETE: поточні значення, пріоритети підписок і типові значення для «Скинути». */
    public record PreferencesView(double gravity, double clusterWeight, double sourceDiversity, double keywordBoost,
                                  boolean useCustomSimilarity, double similarityThreshold, boolean strictLanguages,
                                  List<String> preferredLanguages, List<String> boostKeywords,
                                  List<String> mutedKeywords, List<SourceBoost> sourceBoosts, Settings defaults) {}

    /** Пріоритет підписки у запиті. */
    public record SourceBoostInput(
            @NotNull Long sourceId,
            @NotNull @DecimalMin("0.5") @DecimalMax("2.0") Double boost) {}

    /**
     * Повна заміна налаштувань. {@code sourceBoosts} необов'язковий: передані джерела отримують
     * новий пріоритет, решта лишається без змін.
     */
    public record UpdatePreferences(
            @NotNull @DecimalMin("0.5") @DecimalMax("3.0") Double gravity,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.5") Double clusterWeight,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double sourceDiversity,
            @NotNull @DecimalMin("1.0") @DecimalMax("3.0") Double keywordBoost,
            @NotNull Boolean useCustomSimilarity,
            @NotNull @DecimalMin("0.30") @DecimalMax("0.95") Double similarityThreshold,
            @NotNull Boolean strictLanguages,
            @Size(max = 2) List<@NotBlank @Pattern(regexp = "uk|en", message = "Підтримуються мови uk, en") String> preferredLanguages,
            @Size(max = 20) List<@NotBlank @Size(max = 40) String> boostKeywords,
            @Size(max = 20) List<@NotBlank @Size(max = 40) String> mutedKeywords,
            @Size(max = 500) List<@Valid @NotNull SourceBoostInput> sourceBoosts) {}
}
