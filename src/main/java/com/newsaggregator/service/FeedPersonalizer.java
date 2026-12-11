package com.newsaggregator.service;

import com.newsaggregator.domain.document.NewsArticle;
import com.newsaggregator.intelligence.SimilarityEngine;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Component;

/**
 * Застосовує {@link FeedTuning} до кандидатів стрічки: повторна кластеризація за особистим
 * порогом, фільтри (приховані слова, мова), рейтинг і розмаїття джерел.
 *
 * <h2>Рейтинг</h2>
 * <pre>
 *  Score' = Score(G, α) · boost(джерела) · [keywordBoost, якщо є улюблене слово]
 *                       · [0.6, якщо мова поза списком бажаних і суворий режим вимкнено]
 * </pre>
 * де {@code Score(G, α)} — формула {@link RankingService} з особистими параметрами.
 *
 * <h2>Розмаїття</h2>
 * Жадібне перевпорядкування: наступним обирається матеріал із найбільшим
 * {@code Score' / (1 + 2·d·k)}, де {@code d} — {@code sourceDiversity}, а {@code k} — скільки
 * матеріалів цього джерела вже обрано. Перевпорядковується лише початок, потрібний для
 * поточної сторінки; решта лишається в порядку рейтингу.
 *
 * <h2>Особистий поріг схожості</h2>
 * Кластери будуються під час збору новин із системним порогом, тому для іншого порогу вони
 * уточнюються під час запиту: <b>розділення</b> — учасник відокремлюється від головної статті, якщо
 * {@code J < t}; <b>об'єднання</b> — кластери, головні статті яких мають {@code J >= t}, зливаються.
 * Об'єднання обмежене {@value #MAX_MERGE_GROUPS} найновішими групами, бо потребує порівняння
 * кожної пари; старіші групи лишаються як є.
 */
@Component
public class FeedPersonalizer {
    /** Множник для мов поза списком бажаних, коли режим не суворий. */
    static final double NON_PREFERRED_LANGUAGE_FACTOR = 0.6;
    /** Сила штрафу за кожен уже обраний матеріал того самого джерела (при d = 1). */
    static final double DIVERSITY_STRENGTH = 2.0;
    /** Скільки найновіших груп беруть участь в об'єднанні кластерів. */
    static final int MAX_MERGE_GROUPS = 2000;

    private final RankingService ranking;
    private final SimilarityEngine similarity;

    public FeedPersonalizer(RankingService ranking, SimilarityEngine similarity) {
        this.ranking = ranking;
        this.similarity = similarity;
    }

    /**
     * Повертає кандидатів, відфільтрованих і впорядкованих за особистими налаштуваннями.
     * Змінює лише поля в пам'яті ({@code relevanceScore}, а за {@code collapse} — також
     * {@code duplicateCount}/{@code isPrimaryInCluster}); у MongoDB нічого не записується.
     *
     * @param candidates  новини з підписок за вибраний період
     * @param sourceBoosts sourceId → множник джерела (відсутнє = 1.0)
     * @param collapse    чи згортати дублікати (повторна кластеризація, якщо задано особистий поріг);
     *                    {@code candidates} тоді мають містити й неголовні статті кластерів
     * @param needed      скільки елементів від початку потрібно для поточної сторінки
     */
    public List<NewsArticle> personalize(List<NewsArticle> candidates, FeedTuning tuning,
                                         Map<Long, Double> sourceBoosts, Instant now,
                                         boolean collapse, int needed) {
        Double threshold = tuning.customSimilarityThreshold();
        List<NewsArticle> pool = collapse && threshold != null ? recluster(candidates, threshold) : candidates;

        List<NewsArticle> result = new ArrayList<>(pool.size());
        for (NewsArticle article : pool) {
            if (!isVisible(article, tuning)) continue;
            article.setRelevanceScore(score(article, tuning, sourceBoosts, now));
            result.add(article);
        }
        result.sort(Comparator.comparingDouble(NewsArticle::getRelevanceScore).reversed()
                .thenComparing(NewsArticle::getPublishedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        return diversify(result, tuning.sourceDiversity(), needed);
    }

    // ---------------------------------------------------------------- фільтри

    boolean isVisible(NewsArticle article, FeedTuning tuning) {
        if (!tuning.mutedKeywords().isEmpty() && containsAny(article, tuning.mutedKeywords())) return false;
        if (tuning.filtersByLanguage()) {
            String lang = TextLanguage.detect(article.getContent());
            // Невизначену мову не відсікаємо: краще показати зайве, ніж втратити новину.
            return TextLanguage.UNKNOWN.equals(lang) || tuning.preferredLanguages().contains(lang);
        }
        return true;
    }

    private static boolean containsAny(NewsArticle article, List<String> keywords) {
        String haystack = ((article.getContent() == null ? "" : article.getContent()) + ' '
                + (article.getSourceTitle() == null ? "" : article.getSourceTitle())).toLowerCase(Locale.ROOT);
        for (String keyword : keywords) {
            if (haystack.contains(keyword)) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- рейтинг

    double score(NewsArticle article, FeedTuning tuning, Map<Long, Double> sourceBoosts, Instant now) {
        if (article.getPublishedAt() == null) return 0.0;
        double value = ranking.calculateScore(article, now, tuning.gravity(), tuning.clusterWeight());
        value *= sourceBoosts.getOrDefault(article.getSourceId(), 1.0);
        if (!tuning.boostKeywords().isEmpty() && containsAny(article, tuning.boostKeywords())) {
            value *= tuning.keywordBoost();
        }
        if (!tuning.preferredLanguages().isEmpty() && !tuning.strictLanguages()) {
            String lang = TextLanguage.detect(article.getContent());
            if (!TextLanguage.UNKNOWN.equals(lang) && !tuning.preferredLanguages().contains(lang)) {
                value *= NON_PREFERRED_LANGUAGE_FACTOR;
            }
        }
        return value;
    }

    // ---------------------------------------------------------------- розмаїття

    /** Жадібне перевпорядкування початку списку; див. опис класу. */
    List<NewsArticle> diversify(List<NewsArticle> sorted, double diversity, int needed) {
        int n = sorted.size();
        if (diversity <= 0 || n < 2 || needed < 2) return sorted;
        int target = Math.min(needed, n);
        boolean[] used = new boolean[n];
        Map<Long, Integer> picked = new HashMap<>();
        List<NewsArticle> out = new ArrayList<>(n);

        for (int pos = 0; pos < target; pos++) {
            int best = -1;
            double bestAdjusted = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < n; i++) {
                if (used[i]) continue;
                NewsArticle candidate = sorted.get(i);
                // Список відсортовано за спаданням, а штраф лише зменшує значення: далі шукати немає сенсу.
                if (best >= 0 && candidate.getRelevanceScore() <= bestAdjusted) break;
                int already = picked.getOrDefault(sourceKey(candidate), 0);
                double adjusted = candidate.getRelevanceScore() / (1.0 + DIVERSITY_STRENGTH * diversity * already);
                if (adjusted > bestAdjusted) {
                    bestAdjusted = adjusted;
                    best = i;
                }
            }
            used[best] = true;
            NewsArticle chosen = sorted.get(best);
            picked.merge(sourceKey(chosen), 1, Integer::sum);
            out.add(chosen);
        }
        for (int i = 0; i < n; i++) {
            if (!used[i]) out.add(sorted.get(i));
        }
        return out;
    }

    private static long sourceKey(NewsArticle article) {
        return article.getSourceId() == null ? -1L : article.getSourceId();
    }

    // ---------------------------------------------------------------- кластеризація

    /** Група: головна стаття та кількість її дублікатів. */
    private static final class Group {
        final NewsArticle representative;
        int duplicates;

        Group(NewsArticle representative) {
            this.representative = representative;
        }
    }

    /**
     * Уточнює збережені кластери під поріг {@code t}: розділення, потім об'єднання.
     * Повертає лише головні статті з виставленими {@code duplicateCount} і {@code isPrimaryInCluster}.
     */
    List<NewsArticle> recluster(List<NewsArticle> candidates, double t) {
        // 1. Розділення: групуємо за збереженим кластером.
        Map<String, List<NewsArticle>> byCluster = new LinkedHashMap<>();
        for (NewsArticle a : candidates) {
            String key = a.getClusterId() == null || a.getClusterId().isBlank() ? "solo:" + a.getId() : a.getClusterId();
            byCluster.computeIfAbsent(key, k -> new ArrayList<>()).add(a);
        }
        List<Group> groups = new ArrayList<>();
        for (List<NewsArticle> members : byCluster.values()) {
            NewsArticle rep = members.stream().filter(NewsArticle::isPrimaryInCluster).findFirst()
                    .orElseGet(() -> members.stream().min(EARLIEST_FIRST).orElseThrow());
            Group group = new Group(rep);
            for (NewsArticle member : members) {
                if (member == rep) continue;
                // Без шинглів (старі записи) довіряємо збереженому кластеру.
                if (isEmpty(rep) || isEmpty(member) || similarity.jaccard(rep.getTokensSet(), member.getTokensSet()) >= t) {
                    group.duplicates++;
                } else {
                    groups.add(new Group(member));
                }
            }
            groups.add(group);
        }

        // 2. Об'єднання: найраніша стаття стає головною, як і під час збору новин.
        groups.sort(Comparator.comparing((Group g) -> g.representative.getPublishedAt(),
                Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(g -> String.valueOf(g.representative.getId())));
        List<Group> kept = new ArrayList<>(groups.size());
        int skip = Math.max(0, groups.size() - MAX_MERGE_GROUPS); // старіші групи не зливаємо
        List<Group> mergeable = new ArrayList<>(groups.size() - skip);
        for (int i = 0; i < groups.size(); i++) {
            if (i < skip) kept.add(groups.get(i)); else mergeable.add(groups.get(i));
        }
        List<Group> merged = new ArrayList<>(mergeable.size());
        for (Group group : mergeable) {
            Group target = null;
            double bestScore = 0;
            if (!isEmpty(group.representative)) {
                for (Group candidate : merged) {
                    Set<String> a = group.representative.getTokensSet();
                    Set<String> b = candidate.representative.getTokensSet();
                    if (b == null || b.isEmpty()) continue;
                    // J <= min/max: множини, надто різні за розміром, не можуть досягти порогу.
                    if (Math.min(a.size(), b.size()) < t * Math.max(a.size(), b.size())) continue;
                    double j = similarity.jaccard(a, b);
                    if (j >= t && j > bestScore) {
                        bestScore = j;
                        target = candidate;
                    }
                }
            }
            if (target != null) target.duplicates += group.duplicates + 1;
            else merged.add(group);
        }
        kept.addAll(merged);

        List<NewsArticle> result = new ArrayList<>(kept.size());
        for (Group g : kept) {
            g.representative.setDuplicateCount(g.duplicates);
            g.representative.setPrimaryInCluster(true);
            result.add(g.representative);
        }
        return result;
    }

    private static final Comparator<NewsArticle> EARLIEST_FIRST =
            Comparator.comparing(NewsArticle::getPublishedAt, Comparator.nullsLast(Comparator.naturalOrder()));

    private static boolean isEmpty(NewsArticle a) {
        return a.getTokensSet() == null || a.getTokensSet().isEmpty();
    }
}
