package com.newsaggregator.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.newsaggregator.config.AppProperties;
import com.newsaggregator.domain.document.NewsArticle;
import com.newsaggregator.intelligence.nlp.TextPreprocessor;
import com.newsaggregator.repository.mongo.NewsArticleRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Перевірка вимоги продуктивності НФВ 2.3 для SimilarityEngine.
 *
 * <p>Тест використовує справжній TextPreprocessor, тому вимірює не лише
 * математичну операцію Жаккара, а й очищення двох текстів, токенізацію,
 * побудову шинглів, пошук кандидата та кластеризацію через SimilarityEngine.
 * MongoDB замінено Mockito-моком із невеликим in-memory сховищем, щоб вимір
 * не залежав від запуску зовнішнього сервера бази даних або мережі.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SimilarityEngine — продуктивність (НФВ 2.3)")
class SimilarityPerformanceTest {

    private static final int NEWS_LENGTH = 2_000;
    private static final double SIMILARITY_THRESHOLD = 0.65;
    private static final Duration MAX_EXECUTION_TIME = Duration.ofMillis(200);

    /*
     * Спільна частина двох матеріалів описує одну подію — плановий ремонт мосту.
     * Вона навмисно довша за 2 000 символів: разом із різними вступами обидва
     * тексти можна обрізати до однакової заданої довжини, зберігши спільний
     * основний зміст і достатнє перекриття біграм для реального порівняння.
     */
    private static final String SHARED_NEWS_BODY = """
            У місті розпочали поетапний ремонт транспортного мосту, який з’єднує центральну частину з густонаселеними районами на лівому березі. Підготовчі роботи стартували після технічного обстеження конструкцій, проведеного фахівцями комунального підприємства та незалежними інженерами. На першому етапі дорожники оновлять покриття проїзної частини, відремонтують деформаційні шви й перевірять стан водовідведення. Основні роботи організують так, щоб зберегти рух громадського транспорту та доступ екстрених служб.

            За даними міської адміністрації, обстеження виявило ділянки, де через тривалу експлуатацію та перепади температур пошкодилося захисне покриття. Інженери також перевірять опори, металеві елементи та бетонні поверхні, а результати кожного етапу внесуть до технічного звіту. Підрядник має використовувати матеріали, придатні для інтенсивного транспортного навантаження та сезонних змін погоди. Представники міста наголошують, що перелік робіт може коригуватися після відкриття окремих конструктивних елементів.

            На час ремонту рух організують почергово окремими смугами. Водіям рекомендують заздалегідь планувати маршрут і стежити за тимчасовими дорожніми знаками. Автобусні маршрути продовжать курсувати мостом, однак можливі короткочасні затримки в години пік. Для пішоходів облаштують захищений коридор, а доступ до зупинок громадського транспорту позначать додатковими вказівниками. Міські служби обіцяють регулярно повідомляти про зміни схеми руху.

            Окрему увагу приділять безпеці працівників та мешканців прилеглих кварталів. Будівельний майданчик відокремлять бар’єрами, а роботи з підвищеним рівнем шуму планують виконувати вдень. Після завершення кожної ділянки інженери проведуть контроль якості й перевірять, чи відповідає виконаний ремонт проєктним вимогам. У разі несприятливих погодних умов графік можуть тимчасово змінити, щоб не погіршувати якість матеріалів і не створювати додаткових ризиків.

            Фінансування передбачили в міській програмі оновлення транспортної інфраструктури. В адміністрації зазначають, що кошторис охоплює матеріали, роботу спеціалізованої техніки, лабораторний контроль та заходи з організації руху. Інформацію про етапи виконання, використані кошти й очікувані строки публікуватимуть на офіційному ресурсі громади. Після завершення робіт міст планують відкрити у звичайному режимі, а стан оновлених ділянок перевірятимуть під час планових оглядів.
            """;

    /* Вступи відрізняються формулюванням, як у двох редакційних матеріалах про одну подію. */
    private static final String NEWS_TEXT_A = fixedLength(
            "КИЇВ. Міська рада повідомила про початок поетапного ремонту транспортного мосту. "
                    + "Роботи мають підвищити безпеку руху та продовжити строк служби споруди.\n\n"
                    + SHARED_NEWS_BODY);

    private static final String NEWS_TEXT_B = fixedLength(
            "КИЇВ. У столиці стартувало оновлення мосту, що сполучає центр із житловими районами. "
                    + "Міські служби обіцяють проводити роботи поетапно, не зупиняючи транспорт.\n\n"
                    + SHARED_NEWS_BODY);

    @Mock
    private NewsArticleRepository repository;

    /** Імітація документів, уже збережених у MongoDB. */
    private final List<NewsArticle> storedArticles = new ArrayList<>();

    private SimilarityEngine engine;
    private int generatedId;

    @BeforeEach
    void setUp() {
        storedArticles.clear();
        generatedId = 0;

        // Ті самі базові параметри, що й у application.yml: біграми, поріг 0.65, вікно 48 годин.
        AppProperties properties = new AppProperties(
                new AppProperties.Jaccard(SIMILARITY_THRESHOLD, Duration.ofHours(48), 1.25),
                null, null, null, new AppProperties.Nlp(2));

        // Реальний препроцесор потрібен, щоб у вимір потрапили очищення тексту й побудова шинглів.
        TextPreprocessor preprocessor = new TextPreprocessor(properties);
        engine = new SimilarityEngine(repository, preprocessor, properties);

        // Повертаємо лише головні статті в часовому вікні — так само, як це робить Mongo-запит.
        when(repository.findPrimaryPublishedSince(any(Instant.class))).thenAnswer(invocation -> {
            Instant since = invocation.getArgument(0);
            return storedArticles.stream()
                    .filter(NewsArticle::isPrimaryInCluster)
                    .filter(article -> article.getPublishedAt() != null
                            && !article.getPublishedAt().isBefore(since))
                    .toList();
        });

        // Імітуємо save(): присвоюємо id та додаємо новий документ до тестового сховища.
        when(repository.save(any(NewsArticle.class))).thenAnswer(invocation -> {
            NewsArticle article = invocation.getArgument(0);
            if (article.getId() == null) {
                article.setId("performance-test-" + generatedId++);
            }
            if (!storedArticles.contains(article)) {
                storedArticles.add(article);
            }
            return article;
        });
    }

    @Test
    @DisplayName("Дві новини по 2 000 символів обробляються та порівнюються менш ніж за 200 мс")
    void processesTwo2000CharacterNewsArticlesWithin200Milliseconds() {
        // Arrange: гарантуємо, що вхідні дані відповідають розміру з НФВ 2.3.
        assertEquals(NEWS_LENGTH, NEWS_TEXT_A.length(), "Перша тестова новина має містити рівно 2 000 символів");
        assertEquals(NEWS_LENGTH, NEWS_TEXT_B.length(), "Друга тестова новина має містити рівно 2 000 символів");

        // Друга новина публікується пізніше, тому перша залишається головною статтею кластера.
        Instant now = Instant.now();
        NewsArticle first = newArticle(NEWS_TEXT_A, now.minus(Duration.ofMinutes(2)));
        NewsArticle second = newArticle(NEWS_TEXT_B, now.minus(Duration.ofMinutes(1)));

        // Act: assertTimeout вимірює час усієї операції в потоці тесту (без запуску окремого потоку).
        // Усередині межі 200 мс виконуються: препроцесинг обох текстів, пошук кандидата,
        // порівняння шинглів усередині SimilarityEngine, збереження результату та прямий Jaccard.
        long[] measuredNanos = new long[1];
        SimilarityResult result = assertTimeout(MAX_EXECUTION_TIME, () -> {
            long startedAt = System.nanoTime();

            NewsArticle processedFirst = engine.processNewArticle(first);
            NewsArticle processedSecond = engine.processNewArticle(second);
            double jaccard = engine.jaccard(
                    processedFirst.getTokensSet(), processedSecond.getTokensSet());

            measuredNanos[0] = System.nanoTime() - startedAt;
            return new SimilarityResult(processedFirst, processedSecond, jaccard);
        }, "НФВ 2.3 порушено: повний цикл має вкладатися у 200 мс");

        // Assert: оцінка лежить у [0, 1], а схожі матеріали справді зіставлені в одному кластері.
        assertTrue(result.jaccard() >= SIMILARITY_THRESHOLD,
                "Тексти однієї події мають пройти поріг схожості; J = " + result.jaccard());
        assertEquals(result.first().getClusterId(), result.second().getClusterId(),
                "Друга новина має приєднатися до кластера першої");
        assertTrue(measuredNanos[0] < MAX_EXECUTION_TIME.toNanos(),
                () -> "Виміряний час перевищив 200 мс: " + Duration.ofNanos(measuredNanos[0]).toMillis() + " мс");
    }

    /** Створює новину з текстом і фіксованим часом публікації. */
    private static NewsArticle newArticle(String content, Instant publishedAt) {
        NewsArticle article = new NewsArticle();
        article.setContent(content);
        article.setPublishedAt(publishedAt);
        return article;
    }

    /** Обрізає сформований матеріал до рівно 2 000 символів. */
    private static String fixedLength(String text) {
        if (text.length() < NEWS_LENGTH) {
            throw new IllegalStateException("Тестовий текст коротший за " + NEWS_LENGTH + " символів");
        }
        return text.substring(0, NEWS_LENGTH);
    }

    /** Результат вимірюваної операції, потрібний для перевірок після завершення таймера. */
    private record SimilarityResult(NewsArticle first, NewsArticle second, double jaccard) {}
}
