package com.newsaggregator.service;

import static com.newsaggregator.controller.dto.PreferencesDtos.*;

import com.newsaggregator.config.AppProperties;
import com.newsaggregator.domain.entity.UserFeedPreferences;
import com.newsaggregator.domain.entity.UserSubscription;
import com.newsaggregator.repository.jpa.UserFeedPreferencesRepository;
import com.newsaggregator.repository.jpa.UserRepository;
import com.newsaggregator.repository.jpa.UserSubscriptionRepository;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Читання та збереження персональних налаштувань стрічки.
 * Поки користувач нічого не зберіг, діють типові значення з {@code app.time-decay.*} та
 * {@code app.jaccard.threshold}; «Скинути» повертає саме їх.
 */
@Service
@RequiredArgsConstructor
public class FeedPreferencesService {
    private final UserFeedPreferencesRepository preferences;
    private final UserSubscriptionRepository subscriptions;
    private final UserRepository users;
    private final AppProperties properties;

    /** Ефективні налаштування для стрічки (збережені або типові). */
    @Transactional(readOnly = true)
    public FeedTuning tuning(Long userId) {
        return preferences.findByUserId(userId).map(this::toTuning).orElseGet(this::defaults);
    }

    @Transactional(readOnly = true)
    public PreferencesView get(Long userId) {
        return view(userId);
    }

    @Transactional
    public PreferencesView update(Long userId, UpdatePreferences r) {
        UserFeedPreferences p = preferences.findByUserId(userId).orElseGet(() -> {
            UserFeedPreferences created = new UserFeedPreferences();
            created.setUser(users.getReferenceById(userId));
            return created;
        });
        p.setGravity(r.gravity());
        p.setClusterWeight(r.clusterWeight());
        p.setSourceDiversity(r.sourceDiversity());
        p.setKeywordBoost(r.keywordBoost());
        p.setUseCustomSimilarity(r.useCustomSimilarity());
        p.setSimilarityThreshold(r.similarityThreshold());
        p.setStrictLanguages(r.strictLanguages());
        replace(p.getPreferredLanguages(), normalizeLanguages(r.preferredLanguages()));
        replace(p.getBoostKeywords(), normalizeKeywords(r.boostKeywords()));
        replace(p.getMutedKeywords(), normalizeKeywords(r.mutedKeywords()));
        preferences.save(p);

        if (r.sourceBoosts() != null) {
            Map<Long, Double> requested = new HashMap<>();
            r.sourceBoosts().forEach(b -> requested.put(b.sourceId(), b.boost()));
            // Невідомі або вже скасовані підписки ігноруємо: вкладка могла застаріти.
            for (UserSubscription s : subscriptions.findByUserId(userId)) {
                Double boost = s.getSource() == null ? null : requested.get(s.getSource().getId());
                if (boost != null) s.setBoost(boost);
            }
        }
        return view(userId);
    }

    /** Видаляє збережені налаштування та скидає пріоритети всіх підписок до 1.0. */
    @Transactional
    public PreferencesView reset(Long userId) {
        preferences.deleteByUserId(userId);
        subscriptions.findByUserId(userId).forEach(s -> s.setBoost(1.0));
        return view(userId);
    }

    // ------------------------------------------------------------------

    private PreferencesView view(Long userId) {
        FeedTuning t = tuning(userId);
        List<SourceBoost> boosts = subscriptions.findByUserId(userId).stream()
                .filter(s -> s.getSource() != null)
                .map(s -> new SourceBoost(s.getSource().getId(), s.getBoost()))
                .toList();
        return new PreferencesView(t.gravity(), t.clusterWeight(), t.sourceDiversity(), t.keywordBoost(),
                t.useCustomSimilarity(), t.similarityThreshold(), t.strictLanguages(),
                sorted(new LinkedHashSet<>(normalizeLanguages(new ArrayList<>(t.preferredLanguages())))), t.boostKeywords(), t.mutedKeywords(), boosts, settings(defaults()));
    }

    private FeedTuning toTuning(UserFeedPreferences p) {
        return new FeedTuning(p.getGravity(), p.getClusterWeight(), p.getSourceDiversity(), p.getKeywordBoost(),
                p.isUseCustomSimilarity(), p.getSimilarityThreshold(), p.isStrictLanguages(),
                new LinkedHashSet<>(normalizeLanguages(new ArrayList<>(p.getPreferredLanguages()))), List.copyOf(p.getBoostKeywords()),
                List.copyOf(p.getMutedKeywords()), globalThreshold());
    }

    /** Типові значення: системна конфігурація, обмежена допустимими межами. */
    FeedTuning defaults() {
        AppProperties.TimeDecay decay = properties.timeDecay();
        double gravity = decay == null ? 1.5 : clamp(decay.gravity(), GRAVITY_MIN, GRAVITY_MAX);
        double weight = decay == null ? 0.35 : clamp(decay.clusterWeight(), CLUSTER_WEIGHT_MIN, CLUSTER_WEIGHT_MAX);
        double threshold = clamp(globalThreshold(), SIMILARITY_MIN, SIMILARITY_MAX);
        return new FeedTuning(gravity, weight, 0.0, 1.5, false, threshold, false,
                Set.of(), List.of(), List.of(), globalThreshold());
    }

    private double globalThreshold() {
        return properties.jaccard() == null ? 0.65 : properties.jaccard().threshold();
    }

    private static Settings settings(FeedTuning t) {
        return new Settings(t.gravity(), t.clusterWeight(), t.sourceDiversity(), t.keywordBoost(),
                t.useCustomSimilarity(), t.similarityThreshold(), t.strictLanguages(),
                sorted(new LinkedHashSet<>(normalizeLanguages(new ArrayList<>(t.preferredLanguages())))), t.boostKeywords(), t.mutedKeywords());
    }

    private static List<String> sorted(Set<String> values) {
        return values.stream().sorted().toList();
    }

    private static double clamp(double v, double min, double max) {
        return Double.isFinite(v) ? Math.max(min, Math.min(max, v)) : min;
    }

    private static <T> void replace(Collection<T> target, Collection<T> values) {
        target.clear();
        target.addAll(values);
    }

    static List<String> normalizeLanguages(List<String> values) {
        if (values == null) return List.of();
        return values.stream().map(v -> v.trim().toLowerCase(Locale.ROOT))
                .filter(TextLanguage.SUPPORTED::contains).distinct().toList();
    }

    /** Обрізає пробіли, зводить до нижнього регістру, прибирає порожні й повторні слова. */
    static List<String> normalizeKeywords(List<String> values) {
        if (values == null) return List.of();
        return values.stream()
                .map(v -> v.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT))
                .filter(v -> !v.isEmpty()).distinct().limit(MAX_KEYWORDS).toList();
    }
}
