package com.newsaggregator.service;

import com.newsaggregator.config.AppProperties;
import com.newsaggregator.domain.document.NewsArticle;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.BulkOperations.BulkMode;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Динамічне ранжування новин за моделлю часового затухання з урахуванням підтвердження
 * події іншими джерелами.
 *
 * <h2>Формула</h2>
 * <pre>
 *            1 + α · ln(1 + duplicateCount)
 *  Score = ──────────────────────────────────
 *                  (t_hours + 2) ^ G
 * </pre>
 * <ul>
 *   <li>{@code t_hours} — вік публікації в годинах на момент розрахунку, не менше 0
 *       (годинник джерела може трохи випереджати серверний);</li>
 *   <li>{@code G} ({@code app.time-decay.gravity}) — гравітація: чим більша, тим швидше
 *       новина «тоне» у стрічці;</li>
 *   <li>{@code α} ({@code app.time-decay.cluster-weight}) — вага підтвердження: кожен
 *       дублікат у кластері підсилює новину, але логарифм робить внесок спадним
 *       (10 дублікатів не дають у 10 разів більше, ніж 1).</li>
 * </ul>
 * Зсув {@code +2} у знаменнику не дає рейтингу «вибухнути» для щойно опублікованих новин
 * (при {@code t = 0} знаменник дорівнює {@code 2^G}, а не 0).
 *
 * <h2>Перерахунок</h2>
 * Рейтинг залежить від поточного часу, тож збережене значення швидко застаріває.
 * {@link #recalculateActiveScores()} періодично оновлює {@code relevanceScore} головних
 * статей кластерів за останні {@code app.time-decay.active-window} (дефолт — 7 днів).
 * Дублікати (не головні статті) у стрічку не потрапляють, тому їх рейтинг не оновлюється.
 */
@Slf4j
@Service
public class RankingService {

    /** Мілісекунд в одній годині. */
    private static final double MILLIS_PER_HOUR = 3_600_000.0;
    /** Зсув віку у формулі: {@code (t + AGE_OFFSET_HOURS)^G}. */
    private static final double AGE_OFFSET_HOURS = 2.0;
    /** Скільки оновлень відправляється в MongoDB одним пакетом. */
    private static final int BATCH_SIZE = 500;

    private final MongoTemplate mongo;
    private final AppProperties.TimeDecay settings;

    /**
     * @throws IllegalArgumentException якщо {@code gravity} або {@code cluster-weight} від'ємні
     *                                  чи не є скінченними числами, або вікно не додатне
     */
    public RankingService(MongoTemplate mongo, AppProperties properties) {
        this.mongo = Objects.requireNonNull(mongo, "mongo");
        this.settings = Objects.requireNonNull(properties.timeDecay(), "app.time-decay");
        if (!isNonNegativeFinite(settings.gravity())
                || !isNonNegativeFinite(settings.clusterWeight())
                || settings.activeWindow() == null
                || settings.activeWindow().isNegative() || settings.activeWindow().isZero()) {
            throw new IllegalArgumentException("Некоректні параметри app.time-decay: " + settings);
        }
    }

    /**
     * Обчислює рейтинг актуальності однієї новини на момент {@code referenceTime}.
     * Чиста функція: нічого не читає з бази й не змінює статтю.
     *
     * @param article       новина з заповненими {@code publishedAt} та {@code duplicateCount}
     * @param referenceTime момент, відносно якого вимірюється вік
     * @return додатне число; більше значення — вищий пріоритет у стрічці
     * @throws NullPointerException     якщо будь-який аргумент {@code null}
     * @throws IllegalArgumentException якщо у статті не задано {@code publishedAt}
     */
    public double calculateScore(NewsArticle article, Instant referenceTime) {
        return calculateScore(article, referenceTime, settings.gravity(), settings.clusterWeight());
    }

    /**
     * Те саме, що {@link #calculateScore(NewsArticle, Instant)}, але з власними {@code G} і {@code α}
     * (персональне налаштування стрічки замість системних {@code app.time-decay.*}).
     *
     * @param gravity       {@code G}, скінченне число ≥ 0
     * @param clusterWeight {@code α}, скінченне число ≥ 0
     * @throws IllegalArgumentException якщо параметри некоректні або не задано {@code publishedAt}
     */
    public double calculateScore(NewsArticle article, Instant referenceTime, double gravity, double clusterWeight) {
        Objects.requireNonNull(article, "article");
        Objects.requireNonNull(referenceTime, "referenceTime");
        if (!isNonNegativeFinite(gravity) || !isNonNegativeFinite(clusterWeight)) {
            throw new IllegalArgumentException("Некоректні параметри рейтингу: gravity=" + gravity
                    + ", clusterWeight=" + clusterWeight);
        }
        Instant publishedAt = article.getPublishedAt();
        if (publishedAt == null) {
            throw new IllegalArgumentException("Не задано publishedAt для статті " + article.getId());
        }

        // Вік у годинах (дробовий). Від'ємний вік → 0: джерело «з майбутнього» не отримує бонусу.
        double ageHours = Math.max(0.0,
                Duration.between(publishedAt, referenceTime).toMillis() / MILLIS_PER_HOUR);

        // ln(1 + d) через log1p — точніше для малих d; max(0, …) захищає від некоректного лічильника.
        double confirmation = 1.0 + clusterWeight
                * Math.log1p(Math.max(0, article.getDuplicateCount()));

        return confirmation / Math.pow(ageHours + AGE_OFFSET_HOURS, gravity);
    }

    /**
     * Перераховує {@code relevanceScore} головних статей кластерів, опублікованих у межах
     * {@code app.time-decay.active-window}. Запускається з паузою
     * {@code app.time-decay.recalculation-interval} (дефолт — 15 хвилин) після завершення
     * попереднього запуску, тому запуски не накладаються.
     *
     * <p>Особливості реалізації:
     * <ul>
     *   <li>читаються лише поля {@code publishedAt} і {@code duplicateCount}, а документи
     *       обробляються потоком — пам'ять не залежить від кількості новин;</li>
     *   <li>записується тільки {@code $set: relevanceScore} (а не {@code save} усього
     *       документа), тому перерахунок не перезаписує {@code duplicateCount} чи кластер,
     *       які паралельно змінює {@code SimilarityEngine};</li>
     *   <li>усі новини рахуються відносно одного моменту {@code now}, щоб порядок у стрічці
     *       був узгодженим;</li>
     *   <li>оновлення йдуть пакетами по {@value #BATCH_SIZE}.</li>
     * </ul>
     */
    @Scheduled(fixedDelayString = "${app.time-decay.recalculation-interval:PT15M}",
               initialDelayString = "PT1M")
    public void recalculateActiveScores() {
        Instant now = Instant.now();
        try {
            int updated = recalculate(now);
            log.info("Перераховано рейтинг новин: {} (вікно {})", updated, settings.activeWindow());
        } catch (RuntimeException e) {
            // Помилка не повинна ламати планувальник: наступний запуск спробує знову.
            log.error("Не вдалося перерахувати рейтинг новин", e);
        }
    }

    /** Перерахунок відносно {@code now}; повертає кількість оновлених статей. */
    int recalculate(Instant now) {
        Query active = Query.query(Criteria.where("isPrimaryInCluster").is(true)
                        .and("publishedAt").gte(now.minus(settings.activeWindow())))
                .cursorBatchSize(BATCH_SIZE);
        active.fields().include("publishedAt").include("duplicateCount"); // _id повертається завжди

        int total = 0;
        BulkOperations batch = newBatch();
        int inBatch = 0;
        try (Stream<NewsArticle> stream = mongo.stream(active, NewsArticle.class)) {
            for (var it = stream.iterator(); it.hasNext(); ) {
                NewsArticle article = it.next();
                batch.updateOne(Query.query(Criteria.where("_id").is(article.getId())),
                        Update.update("relevanceScore", calculateScore(article, now)));
                if (++inBatch == BATCH_SIZE) {
                    batch.execute();
                    total += inBatch;
                    batch = newBatch();
                    inBatch = 0;
                }
            }
        }
        if (inBatch > 0) {
            batch.execute();
            total += inBatch;
        }
        return total;
    }

    /** Новий пакет: BulkOperations не можна використовувати повторно після {@code execute()}. */
    private BulkOperations newBatch() {
        return mongo.bulkOps(BulkMode.UNORDERED, NewsArticle.class);
    }

    private static boolean isNonNegativeFinite(double v) {
        return v >= 0 && Double.isFinite(v);
    }
}
