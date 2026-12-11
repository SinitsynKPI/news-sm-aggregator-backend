package com.newsaggregator.intelligence;

import static org.junit.jupiter.api.Assertions.*;

import com.newsaggregator.config.AppProperties;
import com.newsaggregator.domain.document.NewsArticle;
import com.newsaggregator.intelligence.nlp.TextPreprocessor;
import com.newsaggregator.repository.mongo.NewsArticleRepository;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class SimilarityEngineTest {

    private static final String TEXT = "alpha bravo charlie delta echo foxtrot golf hotel india juliet";

    private final List<NewsArticle> db = new ArrayList<>();
    private final AppProperties props = new AppProperties(
            new AppProperties.Jaccard(0.65, Duration.ofHours(48), 1.25),
            null, null, null, new AppProperties.Nlp(2));
    private final SimilarityEngine engine =
            new SimilarityEngine(repository(), new TextPreprocessor(props), props);

    /** Репозиторій у пам'яті: лише методи, які використовує сервіс. */
    private NewsArticleRepository repository() {
        return (NewsArticleRepository) Proxy.newProxyInstance(
                NewsArticleRepository.class.getClassLoader(),
                new Class<?>[] {NewsArticleRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        NewsArticle a = (NewsArticle) args[0];
                        if (a.getId() == null) {
                            a.setId("id" + db.size());
                            db.add(a);
                        }
                        yield a;
                    }
                    case "findPrimaryPublishedSince" -> db.stream()
                            .filter(a -> a.isPrimaryInCluster()
                                    && !a.getPublishedAt().isBefore((Instant) args[0]))
                            .toList();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private NewsArticle process(String content, int hoursAgo) {
        NewsArticle a = new NewsArticle();
        a.setContent(content);
        a.setPublishedAt(Instant.now().minus(Duration.ofHours(hoursAgo)));
        return engine.processNewArticle(a);
    }

    @Test
    void jaccardValues() {
        assertEquals(0.0, engine.jaccard(Set.of(), Set.of()));
        assertEquals(0.0, engine.jaccard(null, Set.of("a")));
        assertEquals(1.0, engine.jaccard(Set.of("a"), Set.of("a")));
        assertEquals(0.5, engine.jaccard(Set.of("a", "b", "c"), Set.of("b", "c", "d")));
    }

    @Test
    void laterDuplicateJoinsCluster() {
        NewsArticle first = process(TEXT, 5);
        NewsArticle second = process(TEXT, 1);
        assertEquals(first.getClusterId(), second.getClusterId());
        assertTrue(first.isPrimaryInCluster());
        assertFalse(second.isPrimaryInCluster());
        assertEquals(1, first.getDuplicateCount());
    }

    @Test
    void earlierPublicationTakesOver() {
        NewsArticle first = process(TEXT, 1);
        process(TEXT, 0);
        NewsArticle original = process(TEXT, 5);
        assertTrue(original.isPrimaryInCluster());
        assertEquals(2, original.getDuplicateCount());
        assertFalse(first.isPrimaryInCluster());
        assertEquals(0, first.getDuplicateCount());
        assertEquals(first.getClusterId(), original.getClusterId());
    }

    @Test
    void fullerTextTakesOver() {
        NewsArticle first = process(TEXT, 5);
        NewsArticle fuller = process(TEXT + " kilo lima mike", 1); // 12 проти 9 шинглів: J = 0.75
        assertTrue(fuller.isPrimaryInCluster());
        assertFalse(first.isPrimaryInCluster());
    }

    @Test
    void unrelatedEmptyAndStaleStartNewClusters() {
        NewsArticle stale = process(TEXT, 72);
        NewsArticle fresh = process(TEXT, 1);
        NewsArticle other = process("zulu yankee xray whiskey", 1);
        NewsArticle empty1 = process("", 1);
        NewsArticle empty2 = process("", 1);
        assertEquals(5L, db.stream().map(NewsArticle::getClusterId).distinct().count());
        assertTrue(db.stream().allMatch(NewsArticle::isPrimaryInCluster));
        assertEquals(0, stale.getDuplicateCount() + fresh.getDuplicateCount() + other.getDuplicateCount()
                + empty1.getDuplicateCount() + empty2.getDuplicateCount());
    }
}
