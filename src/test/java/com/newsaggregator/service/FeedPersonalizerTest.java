package com.newsaggregator.service;

import static org.junit.jupiter.api.Assertions.*;

import com.newsaggregator.config.AppProperties;
import com.newsaggregator.domain.document.NewsArticle;
import com.newsaggregator.intelligence.SimilarityEngine;
import com.newsaggregator.intelligence.nlp.TextPreprocessor;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.mongodb.core.MongoTemplate;

/** Модульні тести {@link FeedPersonalizer}: чиста логіка, без MongoDB і Spring-контексту. */
@DisplayName("FeedPersonalizer")
class FeedPersonalizerTest {

    private static final Instant NOW = Instant.parse("2026-12-09T12:00:00Z");
    private static final double GLOBAL_THRESHOLD = 0.65;
    private static final String UK_TEXT = "Верховна Рада ухвалила закон про бюджет на наступний рік";
    private static final String EN_TEXT = "Parliament passed the budget bill today in Kyiv";

    private final AppProperties props = new AppProperties(
            new AppProperties.Jaccard(GLOBAL_THRESHOLD, Duration.ofHours(48), 1.25),
            new AppProperties.TimeDecay(1.5, 0.35, Duration.ofDays(7)),
            null, null, new AppProperties.Nlp(2));
    private final FeedPersonalizer personalizer = new FeedPersonalizer(
            new RankingService(Mockito.mock(MongoTemplate.class), props),
            new SimilarityEngine(null, new TextPreprocessor(props), props));

    // ---------------------------------------------------------------- рейтинг

    @Test
    @DisplayName("Більша гравітація сильніше віддає перевагу свіжим новинам")
    void higherGravityWidensGapBetweenFreshAndOld() {
        NewsArticle fresh = article("fresh", 1, "text text", 1, "c1", true, 0);
        NewsArticle old = article("old", 1, "text text", 30, "c2", true, 0);

        run(List.of(fresh, old), tuning(1.5, 0.35, 0, 1.5, false, 0.65, false, Set.of(), List.of(), List.of()), Map.of(), true);
        double mildGap = fresh.getRelevanceScore() / old.getRelevanceScore();
        run(List.of(fresh, old), tuning(3.0, 0.35, 0, 1.5, false, 0.65, false, Set.of(), List.of(), List.of()), Map.of(), true);

        assertTrue(fresh.getRelevanceScore() / old.getRelevanceScore() > mildGap);
    }

    @Test
    @DisplayName("α = 0 вимикає підсилення підтвердженням, α > 0 піднімає новину з дублікатами")
    void clusterWeightControlsConfirmationBoost() {
        NewsArticle confirmed = article("confirmed", 1, "text text", 5, "c1", true, 20);
        NewsArticle newer = article("newer", 2, "text text", 4, "c2", true, 0);

        assertEquals("confirmed", run(List.of(confirmed, newer),
                tuning(1.5, 1.5, 0, 1.5, false, 0.65, false, Set.of(), List.of(), List.of()), Map.of(), true).get(0).getId());
        assertEquals("newer", run(List.of(confirmed, newer),
                tuning(1.5, 0.0, 0, 1.5, false, 0.65, false, Set.of(), List.of(), List.of()), Map.of(), true).get(0).getId());
    }

    @Test
    @DisplayName("Пріоритет джерела множить рейтинг його новин")
    void sourceBoostLiftsOlderItem() {
        NewsArticle fromBoosted = article("boosted", 1, "text text", 3, "c1", true, 0);
        NewsArticle fromOther = article("other", 2, "text text", 2, "c2", true, 0);

        List<NewsArticle> result = run(List.of(fromBoosted, fromOther), defaults(), Map.of(1L, 2.0), true);

        assertEquals("boosted", result.get(0).getId());
    }

    @Test
    @DisplayName("Улюблені слова підвищують, приховані слова виключають новину")
    void keywordsBoostAndMute() {
        NewsArticle budget = article("budget", 1, "Новини про бюджет країни та економіку", 6, "c1", true, 0);
        NewsArticle sport = article("sport", 1, "Спорт: футбол сьогодні і завтра ввечері", 5, "c2", true, 0);

        assertEquals("budget", run(List.of(budget, sport),
                tuning(1.5, 0.35, 0, 3.0, false, 0.65, false, Set.of(), List.of("бюджет"), List.of()), Map.of(), true)
                .get(0).getId());

        List<NewsArticle> muted = run(List.of(budget, sport),
                tuning(1.5, 0.35, 0, 1.5, false, 0.65, false, Set.of(), List.of(), List.of("футбол")), Map.of(), true);
        assertEquals(List.of("budget"), muted.stream().map(NewsArticle::getId).toList());
    }

    // ---------------------------------------------------------------- мови

    @Test
    @DisplayName("Суворий режим мов відсікає інші мови; м'який лише знижує рейтинг; порожній список вимикає фільтр")
    void languagePreferences() {
        NewsArticle uk = article("uk", 1, UK_TEXT, 10, "c1", true, 0);
        NewsArticle en = article("en", 1, EN_TEXT, 1, "c2", true, 0);

        assertEquals(List.of("uk"), ids(run(List.of(uk, en),
                tuning(1.5, 0.35, 0, 1.5, false, 0.65, true, Set.of("uk"), List.of(), List.of()), Map.of(), true)));
        assertEquals(2, run(List.of(uk, en),
                tuning(1.5, 0.35, 0, 1.5, false, 0.65, false, Set.of("uk"), List.of(), List.of()), Map.of(), true).size());
        assertEquals(2, run(List.of(uk, en),
                tuning(1.5, 0.35, 0, 1.5, false, 0.65, true, Set.of(), List.of(), List.of()), Map.of(), true).size());
    }

    @Test
    @DisplayName("TextLanguage розрізняє uk / ru / en і не вгадує на коротких текстах")
    void detectsLanguages() {
        assertEquals(TextLanguage.UK, TextLanguage.detect(UK_TEXT));
        assertEquals(TextLanguage.RU, TextLanguage.detect("Госдума приняла закон об этом, это было съезд"));
        assertEquals(TextLanguage.EN, TextLanguage.detect(EN_TEXT));
        assertEquals(TextLanguage.UNKNOWN, TextLanguage.detect("ok 123"));
        assertEquals(TextLanguage.UNKNOWN, TextLanguage.detect(null));
    }

    // ---------------------------------------------------------------- розмаїття

    @Test
    @DisplayName("Розмаїття підтягує інше джерело вище, не втрачаючи елементів")
    void diversityInterleavesSources() {
        List<NewsArticle> items = new ArrayList<>();
        for (int i = 0; i < 4; i++) items.add(article("a" + i, 1, "text text", i + 1, "ca" + i, true, 0));
        items.add(article("b0", 2, "text text", 5, "cb", true, 0));

        List<NewsArticle> plain = run(items, defaults(), Map.of(), true);
        List<NewsArticle> diverse = run(items,
                tuning(1.5, 0.35, 1.0, 1.5, false, 0.65, false, Set.of(), List.of(), List.of()), Map.of(), true);

        assertEquals(1L, plain.get(1).getSourceId());
        assertEquals("b0", diverse.get(1).getId());
        assertEquals(5, diverse.size());
    }

    // ---------------------------------------------------------------- поріг схожості

    @Test
    @DisplayName("Власний поріг, що збігається із системним, не вмикає повторну кластеризацію")
    void thresholdEqualToGlobalUsesStoredClusters() {
        assertNull(tuning(1.5, 0.35, 0, 1.5, true, GLOBAL_THRESHOLD, false, Set.of(), List.of(), List.of())
                .customSimilarityThreshold());
        assertNull(tuning(1.5, 0.35, 0, 1.5, false, 0.9, false, Set.of(), List.of(), List.of())
                .customSimilarityThreshold());
    }

    @Test
    @DisplayName("Суворіший поріг відокремлює несхожих учасників кластера")
    void stricterThresholdSplitsCluster() {
        NewsArticle primary = withTokens(article("P", 1, "text text", 5, "cl", true, 2), "a", "b", "c", "d", "e");
        NewsArticle similar = withTokens(article("M1", 2, "text text", 4, "cl", false, 0), "a", "b", "c", "d", "e");
        NewsArticle different = withTokens(article("M2", 3, "text text", 3, "cl", false, 0), "a", "x", "y", "z", "w");

        List<NewsArticle> result = run(List.of(primary, similar, different),
                tuning(1.5, 0.35, 0, 1.5, true, 0.9, false, Set.of(), List.of(), List.of()), Map.of(), true);

        assertEquals(2, result.size());
        NewsArticle kept = result.stream().filter(a -> a.getId().equals("P")).findFirst().orElseThrow();
        assertEquals(1, kept.getDuplicateCount());
    }

    @Test
    @DisplayName("М'якший поріг зливає кластери; головною стає найраніша стаття")
    void looserThresholdMergesClusters() {
        NewsArticle first = withTokens(article("X", 1, "text text", 6, "c1", true, 0), "a", "b", "c", "d");
        NewsArticle second = withTokens(article("Y", 2, "text text", 5, "c2", true, 0), "a", "b", "c", "e");

        List<NewsArticle> result = run(List.of(first, second),
                tuning(1.5, 0.35, 0, 1.5, true, 0.5, false, Set.of(), List.of(), List.of()), Map.of(), true);

        assertEquals(1, result.size());
        assertEquals("X", result.get(0).getId());
        assertEquals(1, result.get(0).getDuplicateCount());
    }

    @Test
    @DisplayName("Із showDuplicates (collapse = false) кластери не чіпаються")
    void collapseDisabledKeepsEverything() {
        NewsArticle a = withTokens(article("A", 1, "text text", 5, "cl", true, 1), "a", "b", "c");
        NewsArticle b = withTokens(article("B", 2, "text text", 4, "cl", false, 0), "x", "y", "z");

        assertEquals(2, run(List.of(a, b),
                tuning(1.5, 0.35, 0, 1.5, true, 0.9, false, Set.of(), List.of(), List.of()), Map.of(), false).size());
    }

    // ---------------------------------------------------------------- допоміжне

    private List<NewsArticle> run(List<NewsArticle> items, FeedTuning tuning, Map<Long, Double> boosts, boolean collapse) {
        return personalizer.personalize(new ArrayList<>(items), tuning, boosts, NOW, collapse, 50);
    }

    private static List<String> ids(List<NewsArticle> items) {
        return items.stream().map(NewsArticle::getId).toList();
    }

    private static FeedTuning defaults() {
        return tuning(1.5, 0.35, 0, 1.5, false, GLOBAL_THRESHOLD, false, Set.of(), List.of(), List.of());
    }

    private static FeedTuning tuning(double gravity, double weight, double diversity, double keywordBoost,
                                     boolean custom, double threshold, boolean strict,
                                     Set<String> languages, List<String> boost, List<String> muted) {
        return new FeedTuning(gravity, weight, diversity, keywordBoost, custom, threshold, strict,
                languages, boost, muted, GLOBAL_THRESHOLD);
    }

    private static NewsArticle article(String id, long sourceId, String text, int hoursAgo,
                                       String clusterId, boolean primary, int duplicates) {
        NewsArticle a = new NewsArticle();
        a.setId(id);
        a.setSourceId(sourceId);
        a.setSourceTitle("Source " + sourceId);
        a.setContent(text);
        a.setPublishedAt(NOW.minus(Duration.ofHours(hoursAgo)));
        a.setClusterId(clusterId);
        a.setPrimaryInCluster(primary);
        a.setDuplicateCount(duplicates);
        return a;
    }

    private static NewsArticle withTokens(NewsArticle a, String... tokens) {
        a.setTokensSet(new HashSet<>(Arrays.asList(tokens)));
        return a;
    }
}
