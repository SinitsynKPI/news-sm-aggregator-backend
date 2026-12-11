package com.newsaggregator.intelligence;

import com.newsaggregator.config.AppProperties;
import com.newsaggregator.domain.document.NewsArticle;
import com.newsaggregator.intelligence.nlp.TextPreprocessor;
import com.newsaggregator.repository.mongo.NewsArticleRepository;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;

/**
 * Виявляє дублікати новин і групує їх у кластери.
 *
 * <h2>Математична модель</h2>
 * Кожна новина подається множиною шинглів (див. {@link TextPreprocessor}), а схожість
 * двох новин вимірюється коефіцієнтом Жаккара {@code J(A, B) = |A ∩ B| / |A ∪ B|},
 * де 0 означає відсутність спільних шинглів, а 1 — однакові множини. Для двох порожніх
 * множин значення прийнято за 0. Оскільки {@code J <= min(|A|,|B|) / max(|A|,|B|)},
 * при порозі {@code t} множини, розміри яких різняться більш ніж у {@code 1/t} разів,
 * не можуть потрапити в один кластер.
 *
 * <h2>Формування кластерів</h2>
 * Нова стаття порівнюється лише з головними статтями, опублікованими в межах вікна
 * {@code app.jaccard.window} від поточного моменту. Обирається максимум {@code J};
 * за рівності — раніша публікація. Якщо {@code Jmax >= app.jaccard.threshold},
 * стаття приєднується до кластера, інакше утворює новий. Порівняння тільки з головною
 * статтею не дає кластеру «розповзатися» ланцюжком A≈B≈C, але зміна головної статті
 * змінює і текст, з яким порівнюються наступні.
 *
 * <p>Лічильник {@code duplicateCount} зберігається лише в головній статті.
 *
 * <h2>Узгодженість</h2>
 * Обробка серіалізована в межах одного екземпляра застосунку, щоб паралельні краулери
 * не створили два кластери для однієї події. Для кількох екземплярів потрібне
 * розподілене блокування. Два записи MongoDB не об'єднані транзакцією: збій між ними
 * може лишити неточний лічильник або дві головні статті.
 */
@Service
public class SimilarityEngine {

    private final NewsArticleRepository articles;
    private final TextPreprocessor preprocessor;
    private final AppProperties.Jaccard settings;

    /**
     * @throws IllegalArgumentException якщо поріг не в (0, 1], вікно не додатне
     *                                  або {@code fuller-text-ratio <= 1}
     */
    public SimilarityEngine(NewsArticleRepository articles, TextPreprocessor preprocessor,
                            AppProperties properties) {
        this.articles = articles;
        this.preprocessor = preprocessor;
        this.settings = properties.jaccard();
        if (!(settings.threshold() > 0 && settings.threshold() <= 1)
                || settings.window().isNegative() || settings.window().isZero()
                || !(settings.fullerTextRatio() > 1)) {
            throw new IllegalArgumentException("Некоректні параметри app.jaccard: " + settings);
        }
    }

    /**
     * Коефіцієнт Жаккара. {@code |A ∪ B|} обчислюється як {@code |A| + |B| - |A ∩ B|},
     * тому нові множини не створюються.
     *
     * @return значення з [0, 1]; {@code 0.0}, якщо обидві множини порожні або {@code null}
     */
    public double jaccard(Set<String> a, Set<String> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        Set<String> smaller = a.size() <= b.size() ? a : b;
        Set<String> larger = smaller == a ? b : a;
        long common = smaller.stream().filter(larger::contains).count();
        return (double) common / (a.size() + b.size() - common);
    }

    /**
     * Визначає кластер нової статті та зберігає її. Заповнює {@code tokensSet},
     * {@code clusterId}, {@code isPrimaryInCluster}, {@code duplicateCount}.
     *
     * <p>Нова стаття записується першою: якщо унікальний індекс відхилить повтор,
     * лічильник кластера не зміниться.
     *
     * @param newArticle ще не збережена стаття
     * @return збережена стаття
     * @throws NullPointerException     якщо стаття {@code null}
     * @throws IllegalArgumentException якщо стаття вже має ідентифікатор
     * @throws org.springframework.dao.DuplicateKeyException якщо допис уже є в базі
     */
    public synchronized NewsArticle processNewArticle(NewsArticle newArticle) {
        Objects.requireNonNull(newArticle, "newArticle");
        if (newArticle.getId() != null) {
            throw new IllegalArgumentException("Стаття вже збережена: " + newArticle.getId());
        }
        newArticle.setTokensSet(preprocessor.extractShingles(newArticle.getContent()));

        NewsArticle primary = findBestMatch(newArticle).orElse(null);
        if (primary == null) {
            newArticle.setClusterId(UUID.randomUUID().toString());
            newArticle.setPrimaryInCluster(true);
            newArticle.setDuplicateCount(0);
            return articles.save(newArticle);
        }

        // Статті, збережені до появи кластеризації, не мають clusterId
        if (primary.getClusterId() == null) {
            primary.setClusterId(UUID.randomUUID().toString());
        }
        newArticle.setClusterId(primary.getClusterId());

        if (shouldBecomePrimary(newArticle, primary)) {
            return transferPrimary(primary, newArticle);
        }
        newArticle.setPrimaryInCluster(false);
        newArticle.setDuplicateCount(0);
        NewsArticle saved = articles.save(newArticle);
        primary.setDuplicateCount(primary.getDuplicateCount() + 1);
        articles.save(primary);
        return saved;
    }

    /** Шукає головну статтю з найбільшим J, не меншим за поріг. */
    private Optional<NewsArticle> findBestMatch(NewsArticle article) {
        if (article.getTokensSet().isEmpty()) {
            return Optional.empty();
        }
        NewsArticle best = null;
        double bestScore = 0;
        for (NewsArticle candidate : articles.findPrimaryPublishedSince(Instant.now().minus(settings.window()))) {
            if (candidate.getTokensSet() == null || candidate.getTokensSet().isEmpty()) {
                candidate.setTokensSet(preprocessor.extractShingles(candidate.getContent()));
            }
            double score = jaccard(article.getTokensSet(), candidate.getTokensSet());
            if (score >= settings.threshold()
                    && (best == null || score > bestScore
                        || score == bestScore && isEarlier(candidate, best))) {
                best = candidate;
                bestScore = score;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * Нова стаття стає головною, якщо вона опублікована раніше (ймовірне першоджерело)
     * АБО має щонайменше в {@code fuller-text-ratio} разів більше унікальних шинглів.
     */
    private boolean shouldBecomePrimary(NewsArticle candidate, NewsArticle current) {
        return isEarlier(candidate, current)
                || candidate.getTokensSet().size()
                   >= current.getTokensSet().size() * settings.fullerTextRatio();
    }

    /**
     * Передає статус головної: наступниця отримує лічильник кластера з урахуванням
     * попередньої головної, а та стає звичайним дублікатом. Спершу зберігається
     * наступниця, щоб збій не залишив кластер без головної статті.
     */
    private NewsArticle transferPrimary(NewsArticle current, NewsArticle successor) {
        successor.setPrimaryInCluster(true);
        successor.setDuplicateCount(current.getDuplicateCount() + 1);
        NewsArticle saved = articles.save(successor);
        current.setPrimaryInCluster(false);
        current.setDuplicateCount(0);
        articles.save(current);
        return saved;
    }

    private static boolean isEarlier(NewsArticle a, NewsArticle b) {
        return a.getPublishedAt() != null && b.getPublishedAt() != null
                && a.getPublishedAt().isBefore(b.getPublishedAt());
    }
}
