package com.newsaggregator.intelligence.nlp;

import static org.junit.jupiter.api.Assertions.*;

import com.newsaggregator.config.AppProperties;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TextPreprocessorTest {

    private final TextPreprocessor preprocessor =
            new TextPreprocessor(new AppProperties(null, null, null, null, new AppProperties.Nlp(2)));

    @Test
    void emptyInputGivesEmptySet() {
        assertEquals(Set.of(), preprocessor.extractShingles(null));
        assertEquals(Set.of(), preprocessor.extractShingles("  \n "));
        assertEquals(Set.of(), preprocessor.extractShingles("🔥 https://t.me/x #тег @user і та"));
    }

    @Test
    void invalidSizeIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> preprocessor.extractShingles("текст", 0));
    }

    @Test
    void removesNoise() {
        String raw = "<p>Київ&nbsp;<b>отримав</b></p> 🔥ℹ️1️⃣ https://example.com/a?b=1 t.me/chan "
                + "www.site.ua news@mail.com #новини @user нові   ТРАМВАЇ!!!";
        assertEquals(Set.of("київ отримав", "отримав нові", "нові трамваї"), preprocessor.extractShingles(raw));
    }

    @Test
    void unifiesApostrophesAndUnicodeForms() {
        Set<String> expected = Set.of("об'єкт", "м'яч");
        assertEquals(expected, preprocessor.extractShingles("Об’єкт мʼяч", 1));
        assertEquals(expected, preprocessor.extractShingles("об`єкт м´яч", 1));
        assertEquals(Set.of("район"), preprocessor.extractShingles("раи\u0306о\u0301н", 1));
    }

    @Test
    void filtersStopWordsButKeepsNegation() {
        assertEquals(Set.of("government not", "not approve", "approve budget"),
                preprocessor.extractShingles("The government did not approve the budget"));
        assertEquals(Set.of("уряд не", "не ухвалив"), preprocessor.extractShingles("Уряд не ухвалив"));
    }

    @Test
    void shortTextFallsBackToTokens() {
        assertEquals(Set.of("вибух", "одесі"), preprocessor.extractShingles("Вибух в Одесі", 3));
        assertEquals(Set.of("вибух одесі"), preprocessor.extractShingles("Вибух в Одесі", 2));
    }
}
