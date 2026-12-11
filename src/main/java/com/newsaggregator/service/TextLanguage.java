package com.newsaggregator.service;

import java.util.Set;

/**
 * Проста евристична ідентифікація мови допису за алфавітом (без зовнішніх залежностей).
 *
 * <p>Розрізняє латиницю ({@code en}) та кирилицю за літерами-маркерами: {@code іїєґ} — українська,
 * {@code ыэъё} — російська. Короткий текст або кирилиця без маркерів дають {@link #UNKNOWN}:
 * краще не класифікувати, ніж помилитися й приховати потрібну новину.
 */
public final class TextLanguage {
    public static final String UK = "uk";
    public static final String EN = "en";
    public static final String RU = "ru";
    /** Мову не вдалося визначити. */
    public static final String UNKNOWN = "und";
    /** Коди, які можна обрати у налаштуваннях. */
    public static final Set<String> SUPPORTED = Set.of(UK, EN);

    private static final int SAMPLE_LENGTH = 600;
    private static final int MIN_LETTERS = 10;

    private TextLanguage() {}

    /** @return {@code uk}, {@code en}, {@code ru} або {@link #UNKNOWN} */
    public static String detect(String text) {
        if (text == null || text.isEmpty()) return UNKNOWN;
        int latin = 0, cyrillic = 0, ukMarkers = 0, ruMarkers = 0;
        int end = Math.min(text.length(), SAMPLE_LENGTH);
        for (int i = 0; i < end; i++) {
            char c = text.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) {
                latin++;
            } else if (c >= '\u0400' && c <= '\u04FF') {
                cyrillic++;
                switch (Character.toLowerCase(c)) {
                    case '\u0456', '\u0457', '\u0454', '\u0491' -> ukMarkers++; // і ї є ґ
                    case '\u044B', '\u044D', '\u044A', '\u0451' -> ruMarkers++; // ы э ъ ё
                    default -> { }
                }
            }
        }
        if (latin + cyrillic < MIN_LETTERS) return UNKNOWN;
        if (latin > cyrillic) return EN;
        if (ukMarkers == 0 && ruMarkers == 0) return UNKNOWN;
        return ukMarkers >= ruMarkers ? UK : RU;
    }
}
