package com.newsaggregator.service;

import java.util.List;
import java.util.Set;

/**
 * Ефективні налаштування стрічки користувача: збережені значення або системні типові.
 * Незмінний об'єкт, який {@link FeedPersonalizer} застосовує до кандидатів стрічки.
 *
 * @param gravity             {@code G} часового затухання
 * @param clusterWeight       {@code α} ваги підтвердження кількома джерелами
 * @param sourceDiversity     0..1, сила штрафу за повторні матеріали одного джерела
 * @param keywordBoost        множник для новин із улюбленими словами (≥ 1)
 * @param useCustomSimilarity чи застосовувати {@code similarityThreshold}
 * @param similarityThreshold особистий поріг Жаккара
 * @param strictLanguages     лише бажані мови (діє, якщо список мов не порожній)
 * @param preferredLanguages  бажані мови
 * @param boostKeywords       слова нижнього регістру, що підвищують рейтинг
 * @param mutedKeywords       слова нижнього регістру, що приховують новини
 * @param globalSimilarityThreshold системний поріг, за яким уже побудовані кластери
 */
public record FeedTuning(double gravity, double clusterWeight, double sourceDiversity, double keywordBoost,
                         boolean useCustomSimilarity, double similarityThreshold,
                         boolean strictLanguages, Set<String> preferredLanguages,
                         List<String> boostKeywords, List<String> mutedKeywords,
                         double globalSimilarityThreshold) {

    private static final double EPSILON = 1e-9;

    public FeedTuning {
        preferredLanguages = Set.copyOf(preferredLanguages);
        boostKeywords = List.copyOf(boostKeywords);
        mutedKeywords = List.copyOf(mutedKeywords);
    }

    /**
     * Поріг для повторної кластеризації «на льоту» або {@code null}, якщо достатньо збережених
     * кластерів (власний поріг вимкнено або він збігається із системним).
     */
    public Double customSimilarityThreshold() {
        return useCustomSimilarity && Math.abs(similarityThreshold - globalSimilarityThreshold) > EPSILON
                ? similarityThreshold : null;
    }

    /** Чи треба відфільтровувати матеріали за мовою. */
    public boolean filtersByLanguage() {
        return strictLanguages && !preferredLanguages.isEmpty();
    }
}
