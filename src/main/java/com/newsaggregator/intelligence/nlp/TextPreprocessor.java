package com.newsaggregator.intelligence.nlp;

import com.newsaggregator.config.AppProperties;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Component;

/**
 * Готує текст новини до дедуплікації: перетворює його на множину словесних шинглів,
 * яку можна порівнювати коефіцієнтом Жаккара.
 *
 * <p>Конвеєр: HTML → емодзі та символи → уніфікація Unicode → посилання, e-mail,
 * хештеги, згадки → нижній регістр → токенізація → фільтрація стоп-слів → шингли.
 * Порядок важливий: посилання й хештеги розпізнаються, доки спецсимволи ще на місці.
 *
 * <p>Клас незмінний після створення, тому безпечний для паралельного використання.
 */
@Component
public class TextPreprocessor {

    private static final Pattern KEYCAP = Pattern.compile("[0-9#*]\\uFE0F?\\u20E3");
    // \p{So} охоплює більшість емодзі; ℹ формально є літерою, тому вказаний окремо
    private static final Pattern SYMBOLS = Pattern.compile("[\\p{So}\\p{Sk}&&[^`´]]|\\u2139");
    private static final Pattern INVISIBLE = Pattern.compile("[\\u00AD\\u200B-\\u200D\\u2060\\uFE00-\\uFE0F\\uFEFF]");
    private static final Pattern APOSTROPHES = Pattern.compile("[’‘ʼ′`´＇]");
    private static final Pattern STRESS_MARK = Pattern.compile("\\u0301");
    private static final Pattern URL = Pattern.compile(
            "(?i)(?:(?:https?|ftp)://|\\bwww\\.)\\S+"
            + "|(?<![\\p{L}\\p{N}@._-])(?:[a-z0-9-]+\\.)+[a-z]{2,}/\\S*");
    private static final Pattern EMAIL = Pattern.compile("[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}-]+(?:\\.[\\p{L}\\p{N}-]+)+");
    private static final Pattern TAG_OR_MENTION = Pattern.compile("[#@][\\p{L}\\p{M}\\p{N}_]+");
    private static final Pattern TOKEN = Pattern.compile(
            "[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}]*(?:'[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}]*)*");

    private final int defaultShingleSize;
    private final Set<String> stopWords;

    /**
     * Читає налаштування та завантажує стоп-слова.
     *
     * @param properties параметри застосунку ({@code app.nlp.shingle-size})
     * @throws IllegalArgumentException якщо налаштований розмір шингла менший за 1
     * @throws IllegalStateException    якщо файл стоп-слів відсутній
     */
    public TextPreprocessor(AppProperties properties) {
        this.defaultShingleSize = requirePositive(properties.nlp().shingleSize());
        Set<String> words = new HashSet<>(load("/stopwords/uk.txt"));
        words.addAll(load("/stopwords/en.txt"));
        this.stopWords = Set.copyOf(words);
    }

    /**
     * Будує шингли з розміром із конфігурації.
     *
     * @param rawText сирий текст новини, може бути {@code null}
     * @return те саме, що {@link #extractShingles(String, int)}
     */
    public Set<String> extractShingles(String rawText) {
        return extractShingles(rawText, defaultShingleSize);
    }

    /**
     * Будує множину шинглів із {@code shingleSize} сусідніх значущих слів.
     * Сусідство визначається вже після видалення стоп-слів.
     *
     * <p>Fallback: якщо слів менше за {@code shingleSize}, повертаються окремі токени.
     *
     * @param rawText     сирий текст або HTML, може бути {@code null}
     * @param shingleSize кількість слів у шинглі, не менше 1
     * @return нова змінювана множина; порожня, якщо значущих слів немає
     *         ({@code null}, порожній рядок, лише емодзі, посилання чи стоп-слова)
     * @throws IllegalArgumentException якщо {@code shingleSize < 1}
     */
    public Set<String> extractShingles(String rawText, int shingleSize) {
        requirePositive(shingleSize);
        if (rawText == null || rawText.isBlank()) {
            return new LinkedHashSet<>();
        }
        List<String> tokens = tokenize(normalize(removeNoise(unifyCharacters(stripHtml(rawText)))));
        if (tokens.size() < shingleSize) {
            return new LinkedHashSet<>(tokens);
        }
        Set<String> shingles = new LinkedHashSet<>();
        for (int i = 0; i <= tokens.size() - shingleSize; i++) {
            shingles.add(String.join(" ", tokens.subList(i, i + shingleSize)));
        }
        return shingles;
    }

    /**
     * Етап 1. Прибирає HTML-розмітку й декодує сутності ({@code &amp;}, {@code &nbsp;}).
     * Вміст {@code script} і {@code style} відкидається разом із тегами.
     */
    private static String stripHtml(String text) {
        return Jsoup.parse(text).text();
    }

    /**
     * Етап 2. Видаляє емодзі, піктограми та невидимі символи, а потім уніфікує
     * запис літер (NFKC), апострофи та знімає знаки наголосу. Завдяки цьому
     * візуально однакові слова з різних джерел збігаються.
     */
    private static String unifyCharacters(String text) {
        String s = KEYCAP.matcher(text).replaceAll(" ");
        s = SYMBOLS.matcher(s).replaceAll(" ");
        s = INVISIBLE.matcher(s).replaceAll("");
        s = APOSTROPHES.matcher(s).replaceAll("'"); // до NFKC, який розкладає ´
        s = Normalizer.normalize(s, Normalizer.Form.NFKC);
        return STRESS_MARK.matcher(s).replaceAll("");
    }

    /**
     * Етап 3. Повністю видаляє посилання (зі схемою, з {@code www.} або виду
     * {@code домен/шлях}), e-mail-адреси, хештеги та згадки.
     */
    private static String removeNoise(String text) {
        String s = URL.matcher(text).replaceAll(" ");
        s = EMAIL.matcher(s).replaceAll(" ");
        return TAG_OR_MENTION.matcher(s).replaceAll(" ");
    }

    /** Етап 4. Приводить до нижнього регістру незалежно від локалі сервера. */
    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    /**
     * Етапи 5–6. Виділяє слова та числа й відкидає стоп-слова. Пунктуація, спецсимволи
     * та зайві пробіли не потрапляють до токенів. Апостроф усередині слова
     * зберігається ({@code об'єкт}); дефіс розділяє слова.
     */
    private List<String> tokenize(String text) {
        return TOKEN.matcher(text).results()
                .map(match -> match.group())
                .filter(token -> !stopWords.contains(token))
                .toList();
    }

    private static int requirePositive(int size) {
        if (size < 1) {
            throw new IllegalArgumentException("Розмір шингла має бути не менше 1, отримано " + size);
        }
        return size;
    }

    /** Читає UTF-8 список з ресурсів; порожні рядки та коментарі {@code #} пропускаються. */
    private static Set<String> load(String path) {
        try (InputStream in = TextPreprocessor.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Не знайдено ресурс " + path);
            }
            return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .map(line -> normalize(unifyCharacters(line)))
                    .collect(java.util.stream.Collectors.toSet());
        } catch (IOException e) {
            throw new UncheckedIOException("Не вдалося прочитати " + path, e);
        }
    }
}
