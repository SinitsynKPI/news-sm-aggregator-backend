package com.newsaggregator.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;

import com.newsaggregator.config.AppProperties;
import com.newsaggregator.domain.document.NewsArticle;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Модульні тести {@link RankingService}.
 *
 * <p>MongoTemplate замінений Mockito-моком, тому тести не потребують підключення до MongoDB.
 * Час фіксується через REFERENCE_TIME: calculateScore() отримує момент розрахунку аргументом,
 * отже системний годинник або окремий Clock для цих сценаріїв не потрібні.
 * Усі тести побудовані за схемою Arrange–Act–Assert.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("RankingService")
class RankingServiceTest {

    private static final Instant REFERENCE_TIME = Instant.parse("2026-12-08T12:00:00Z");
    private static final double GRAVITY = 1.5;
    private static final double CLUSTER_WEIGHT = 0.35;
    private static final double DELTA = 1e-12;

    @Mock
    private MongoTemplate mongoTemplate;

    private RankingService rankingService;

    @BeforeEach
    void setUp() {
        // Arrange: сервіс отримує реальний конфігураційний об'єкт,
        // а будь-який доступ до MongoDB ізольований Mockito-моком.
        AppProperties properties = new AppProperties(
                null,
                new AppProperties.TimeDecay(
                        GRAVITY,
                        CLUSTER_WEIGHT,
                        Duration.ofDays(7)),
                null,
                null,
                new AppProperties.Nlp(2));

        rankingService = new RankingService(mongoTemplate, properties);
    }

    // ------------------------------------------------------------------
    // 1. Фактор свіжості (Time Decay)
    // ------------------------------------------------------------------

    @Nested
    @DisplayName("1. Фактор свіжості")
    class TimeDecay {

        @Test
        @DisplayName("Свіжа новина має вищий Score, ніж новина за 24 години")
        void freshArticleGetsHigherScoreThanYesterdayArticle() {
            // Arrange: duplicateCount однаковий, відрізняється лише час публікації.
            NewsArticle freshArticle = article(REFERENCE_TIME, 2);
            NewsArticle yesterdayArticle = article(
                    REFERENCE_TIME.minus(Duration.ofDays(1)), 2);

            // Act: оцінки рахуються від одного й того самого моменту.
            double freshScore = rankingService.calculateScore(freshArticle, REFERENCE_TIME);
            double yesterdayScore = rankingService.calculateScore(yesterdayArticle, REFERENCE_TIME);

            // Assert: через збільшення віку знаменник формули зростає, тому Score зменшується.
            assertTrue(freshScore > yesterdayScore,
                    () -> "Свіжа новина повинна мати більший Score: fresh="
                            + freshScore + ", yesterday=" + yesterdayScore);
            verifyNoInteractions(mongoTemplate);
        }

        @Test
        @DisplayName("Вік у дробових годинах враховується у формулі")
        void fractionalHoursAreUsed() {
            // Arrange: новина опублікована 90 хвилин тому, тобто 1.5 години тому.
            NewsArticle article = article(REFERENCE_TIME.minus(Duration.ofMinutes(90)), 0);
            double expectedScore = 1.0 / Math.pow(1.5 + 2.0, GRAVITY);

            // Act
            double actualScore = rankingService.calculateScore(article, REFERENCE_TIME);

            // Assert: у знаменнику використовується 1.5 + AGE_OFFSET_HOURS.
            assertEquals(expectedScore, actualScore, DELTA);
            verifyNoInteractions(mongoTemplate);
        }

        @Test
        @DisplayName("Публікація з майбутнього не отримує бонусу за від'ємний вік")
        void futurePublicationIsTreatedAsZeroAge() {
            // Arrange: порівнюємо новину, опубліковану зараз, із новиною на 30 хвилин у майбутньому.
            NewsArticle currentArticle = article(REFERENCE_TIME, 1);
            NewsArticle futureArticle = article(REFERENCE_TIME.plus(Duration.ofMinutes(30)), 1);

            // Act
            double currentScore = rankingService.calculateScore(currentArticle, REFERENCE_TIME);
            double futureScore = rankingService.calculateScore(futureArticle, REFERENCE_TIME);

            // Assert: реалізація обмежує від'ємний вік нулем, тому оцінки однакові.
            assertEquals(currentScore, futureScore, DELTA);
            verifyNoInteractions(mongoTemplate);
        }
    }

    // ------------------------------------------------------------------
    // 2. Фактор резонансності (підтвердження іншими джерелами)
    // ------------------------------------------------------------------

    @Nested
    @DisplayName("2. Фактор резонансності")
    class Resonance {

        @Test
        @DisplayName("П'ять дублікатів підвищують Score порівняно з одним джерелом")
        void fiveDuplicatesGiveHigherScoreThanOneDuplicate() {
            // Arrange: однаковий час публікації — різниться тільки кількість дублікатів.
            Instant publishedAt = REFERENCE_TIME.minus(Duration.ofHours(4));
            NewsArticle singleSourceArticle = article(publishedAt, 1);
            NewsArticle widelyReportedArticle = article(publishedAt, 5);

            // Act
            double singleSourceScore = rankingService.calculateScore(
                    singleSourceArticle, REFERENCE_TIME);
            double widelyReportedScore = rankingService.calculateScore(
                    widelyReportedArticle, REFERENCE_TIME);

            // Assert: множник 1 + α * ln(1 + duplicateCount) більший для п'яти дублікатів.
            assertTrue(widelyReportedScore > singleSourceScore,
                    () -> "Новина з п'ятьма дублікатами повинна мати більший Score: five="
                            + widelyReportedScore + ", one=" + singleSourceScore);
            verifyNoInteractions(mongoTemplate);
        }

        @Test
        @DisplayName("Новина з п'ятьма дублікатами випереджає поодиноку після сортування за Score")
        void widelyReportedArticleRanksAheadOfSingleSourceArticle() {
            // Arrange: в обох новин однаковий час публікації, але різна резонансність.
            Instant publishedAt = REFERENCE_TIME.minus(Duration.ofHours(4));
            NewsArticle singleSourceArticle = article(publishedAt, 1);
            NewsArticle widelyReportedArticle = article(publishedAt, 5);

            // До сортування список навмисно містить поодиноку новину першою.
            List<NewsArticle> feed = new ArrayList<>(
                    List.of(singleSourceArticle, widelyReportedArticle));

            // Act: порядок стрічки формується за спаданням оцінки RankingService.
            feed.sort(Comparator.comparingDouble(
                    (NewsArticle item) -> rankingService.calculateScore(item, REFERENCE_TIME))
                    .reversed());

            // Assert: резонансна новина посідає перше місце, поодинока — друге.
            assertSame(widelyReportedArticle, feed.get(0));
            assertSame(singleSourceArticle, feed.get(1));
            verifyNoInteractions(mongoTemplate);
        }

        @Test
        @DisplayName("Збільшення кількості дублікатів підвищує Score зі спадною віддачею")
        void duplicateBoostHasDiminishingReturns() {
            // Arrange: час публікації однаковий для всіх трьох варіантів.
            Instant publishedAt = REFERENCE_TIME.minus(Duration.ofHours(5));
            double scoreWithoutDuplicates = rankingService.calculateScore(
                    article(publishedAt, 0), REFERENCE_TIME);
            double scoreWithOneDuplicate = rankingService.calculateScore(
                    article(publishedAt, 1), REFERENCE_TIME);
            double scoreWithTenDuplicates = rankingService.calculateScore(
                    article(publishedAt, 10), REFERENCE_TIME);

            // Assert: логарифмічний множник підвищує оцінку, але не пропорційно лічильнику.
            assertTrue(scoreWithOneDuplicate > scoreWithoutDuplicates);
            assertTrue(scoreWithTenDuplicates > scoreWithOneDuplicate);
            assertFalse(scoreWithTenDuplicates / scoreWithoutDuplicates >= 10.0);
            verifyNoInteractions(mongoTemplate);
        }
    }

    // ------------------------------------------------------------------
    // 3. Перевірка формули та вхідних даних
    // ------------------------------------------------------------------

    @Nested
    @DisplayName("3. Формула та валідація")
    class FormulaAndValidation {

        @Test
        @DisplayName("Score відповідає формулі часового затухання та резонансності")
        void calculatesScoreAccordingToFormula() {
            // Arrange: вік 10 годин і три дублікати.
            NewsArticle article = article(REFERENCE_TIME.minus(Duration.ofHours(10)), 3);
            double expectedScore = (1.0 + CLUSTER_WEIGHT * Math.log1p(3))
                    / Math.pow(10.0 + 2.0, GRAVITY);

            // Act
            double actualScore = rankingService.calculateScore(article, REFERENCE_TIME);

            // Assert: перевіряємо числовий результат за задокументованою формулою сервісу.
            assertEquals(expectedScore, actualScore, DELTA);
            verifyNoInteractions(mongoTemplate);
        }

        @Test
        @DisplayName("Від'ємний duplicateCount трактується як нуль")
        void negativeDuplicateCountIsIgnored() {
            // Arrange: некоректний від'ємний лічильник має бути нормалізований до 0.
            Instant publishedAt = REFERENCE_TIME.minus(Duration.ofHours(3));
            NewsArticle zeroDuplicates = article(publishedAt, 0);
            NewsArticle negativeDuplicates = article(publishedAt, -5);

            // Act
            double zeroScore = rankingService.calculateScore(zeroDuplicates, REFERENCE_TIME);
            double negativeScore = rankingService.calculateScore(negativeDuplicates, REFERENCE_TIME);

            // Assert: Math.max(0, duplicateCount) робить ці оцінки однаковими.
            assertEquals(zeroScore, negativeScore, DELTA);
            verifyNoInteractions(mongoTemplate);
        }

        @Test
        @DisplayName("Null-аргументи та відсутній publishedAt відхиляються")
        void rejectsInvalidArguments() {
            // Arrange
            NewsArticle withoutPublicationDate = new NewsArticle();

            // Act + Assert: сервіс не може порахувати вік без обов'язкових аргументів.
            assertThrows(NullPointerException.class,
                    () -> rankingService.calculateScore(null, REFERENCE_TIME));
            assertThrows(NullPointerException.class,
                    () -> rankingService.calculateScore(article(REFERENCE_TIME, 0), null));
            assertThrows(IllegalArgumentException.class,
                    () -> rankingService.calculateScore(withoutPublicationDate, REFERENCE_TIME));
            verifyNoInteractions(mongoTemplate);
        }
    }

    /** Допоміжний метод створює мінімальну новину, потрібну для calculateScore(). */
    // ------------------------------------------------------------------
    // Персональні параметри G та α (Feed Tuning)
    // ------------------------------------------------------------------

    @Nested
    @DisplayName("Персональні параметри")
    class PersonalParameters {

        @Test
        @DisplayName("Перевантаження з системними G та α дає той самий результат")
        void overloadWithSystemValuesMatchesDefault() {
            NewsArticle article = article(REFERENCE_TIME.minus(Duration.ofHours(6)), 3);

            assertEquals(rankingService.calculateScore(article, REFERENCE_TIME),
                    rankingService.calculateScore(article, REFERENCE_TIME, GRAVITY, CLUSTER_WEIGHT), DELTA);
        }

        @Test
        @DisplayName("Більша гравітація знижує рейтинг старішої новини")
        void higherGravityLowersScoreOfOlderArticle() {
            NewsArticle article = article(REFERENCE_TIME.minus(Duration.ofHours(10)), 0);

            assertTrue(rankingService.calculateScore(article, REFERENCE_TIME, 3.0, CLUSTER_WEIGHT)
                    < rankingService.calculateScore(article, REFERENCE_TIME, 1.0, CLUSTER_WEIGHT));
        }

        @Test
        @DisplayName("Від'ємні або нескінченні параметри відхиляються")
        void invalidParametersAreRejected() {
            NewsArticle article = article(REFERENCE_TIME, 0);

            assertThrows(IllegalArgumentException.class,
                    () -> rankingService.calculateScore(article, REFERENCE_TIME, -1, CLUSTER_WEIGHT));
            assertThrows(IllegalArgumentException.class,
                    () -> rankingService.calculateScore(article, REFERENCE_TIME, GRAVITY, Double.NaN));
        }
    }

    private static NewsArticle article(Instant publishedAt, int duplicateCount) {
        NewsArticle article = new NewsArticle();
        article.setPublishedAt(publishedAt);
        article.setDuplicateCount(duplicateCount);
        return article;
    }
}
