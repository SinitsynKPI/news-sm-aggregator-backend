package com.newsaggregator.service;

import com.newsaggregator.controller.dto.FeedDtos.*;
import com.newsaggregator.domain.document.ArticleReadEvent;
import com.newsaggregator.domain.document.NewsArticle;
import com.newsaggregator.domain.document.SavedArticle;
import com.newsaggregator.domain.entity.UserSubscription;
import com.newsaggregator.exception.ApiException;
import com.newsaggregator.repository.jpa.UserSubscriptionRepository;
import com.newsaggregator.repository.mongo.ArticleReadEventRepository;
import com.newsaggregator.repository.mongo.NewsArticleRepository;
import com.newsaggregator.repository.mongo.SavedArticleRepository;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Бізнес-логіка персоналізованої стрічки та архіву користувача. */
@Service
@RequiredArgsConstructor
public class NewsFeedService {
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_HOURS_AGO = 24 * 365;
    private static final int PREVIEW_LENGTH = 280;

    private final UserSubscriptionRepository subscriptions;
    private final NewsArticleRepository articles;
    private final SavedArticleRepository savedArticles;
    private final ArticleReadEventRepository readEvents;
    private final MongoTemplate mongo;
    private final RankingService ranking;
    private final FeedPreferencesService preferences;
    private final FeedPersonalizer personalizer;

    /**
     * Повертає лише матеріали активних підписок; Score перераховується від поточного часу з
     * урахуванням збережених налаштувань користувача ({@link FeedPreferencesService}): особисті
     * {@code G} і {@code α}, пріоритет джерел, ключові слова, мови, розмаїття джерел і поріг схожості.
     */
    public PageResponse<FeedItem> feed(Long userId, String category, int hoursAgo,
                                       String search, boolean showDuplicates,
                                       int page, int size) {
        validatePaging(page, size);
        if (hoursAgo < 1 || hoursAgo > MAX_HOURS_AGO) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "hoursAgo має бути в межах 1..8760");
        }

        FeedTuning tuning = preferences.tuning(userId);
        List<UserSubscription> active = activeSubscriptions(userId);
        Map<Long, String> names = customNames(active);
        Map<Long, Double> boosts = sourceBoosts(active);
        if (category != null && !category.isBlank()) {
            active = active.stream()
                    .filter(s -> s.getCategory() != null && s.getCategory().equalsIgnoreCase(category.trim()))
                    .toList();
        }
        Set<Long> sourceIds = active.stream()
                .map(s -> s.getSource().getId())
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (sourceIds.isEmpty()) return emptyPage(page, size);

        Instant now = Instant.now();
        List<Criteria> clauses = new ArrayList<>();
        clauses.add(Criteria.where("sourceId").in(sourceIds));
        clauses.add(Criteria.where("publishedAt").gte(now.minus(Duration.ofHours(hoursAgo))));
        // Із власним порогом схожості кластери уточнюються під час запиту, тому потрібні й неголовні статті.
        boolean recluster = !showDuplicates && tuning.customSimilarityThreshold() != null;
        if (!showDuplicates && !recluster) clauses.add(Criteria.where("isPrimaryInCluster").is(true));

        // Кожне слово пошуку має бути присутнє в тексті. Pattern.quote трактує ввід як текст,
        // а не як довільний regex, тому спеціальні символи користувача безпечні.
        if (search != null && !search.isBlank()) {
            String[] terms = Arrays.stream(search.trim().split("\\s+"))
                    .filter(term -> !term.isBlank())
                    .distinct()
                    .toArray(String[]::new);
            for (String term : terms) {
                String safeTerm = Pattern.quote(term);
                clauses.add(new Criteria().orOperator(
                        Criteria.where("content").regex(safeTerm, "i"),
                        Criteria.where("sourceTitle").regex(safeTerm, "i")));
            }
        }

        Query query = Query.query(new Criteria().andOperator(clauses.toArray(Criteria[]::new)));
        List<NewsArticle> found = mongo.find(query, NewsArticle.class);

        // relevanceScore зберігається в MongoDB як кеш, але залежить від часу й від налаштувань
        // користувача. Для стабільно актуального сортування персоналізатор обчислює його для кожного
        // кандидата від одного instant; розмаїття джерел потребує лише початок списку до кінця сторінки.
        int needed = (int) Math.min((long) (page + 1) * size, Integer.MAX_VALUE);
        found = personalizer.personalize(found, tuning, boosts, now, !showDuplicates, needed);

        long total = found.size();
        int from = pageStart(page, size, total);
        int to = Math.min(from + size, found.size());
        List<FeedItem> content = found.subList(from, to).stream()
                .map(a -> toFeedItem(a, !showDuplicates, names))
                .toList();
        return page(content, page, size, total);
    }

    /** Детальна картка. Відкриття записується як подія читання для статистики. */
    public ArticleDetails details(Long userId, String articleId) {
        NewsArticle article = findArticle(articleId);
        ensureAccessible(userId, article);
        Map<Long, String> names = customNames(subscriptions.findByUserId(userId));

        List<NewsArticle> cluster = article.getClusterId() == null || article.getClusterId().isBlank()
                ? List.of(article)
                : articles.findByClusterIdOrderByPublishedAtAsc(article.getClusterId());
        NewsArticle primary = cluster.stream().filter(NewsArticle::isPrimaryInCluster)
                .findFirst().orElse(article);
        List<DuplicateSource> duplicates = cluster.stream()
                .filter(a -> !a.isPrimaryInCluster())
                .map(a -> new DuplicateSource(a.getId(), displayName(a, names), a.getOriginalUrl(), a.getPublishedAt()))
                .toList();

        Instant now = Instant.now();
        FeedTuning tuning = preferences.tuning(userId);
        ArticleReadEvent event = new ArticleReadEvent();
        event.setUserId(userId);
        event.setArticleId(articleId);
        event.setReadAt(now);
        readEvents.save(event);

        return new ArticleDetails(article.getId(), article.getSourceId(), displayName(article, names),
                article.getExternalPostId(), primary.getOriginalUrl(), article.getContent(),
                safeList(article.getMediaUrls()), article.getPublishedAt(), article.getParsedAt(),
                article.getClusterId(), article.getDuplicateCount(), score(article, now, tuning), duplicates);
    }

    /** Додає матеріал у вибране. Повторний POST є ідемпотентним. */
    public SavedItem save(Long userId, String articleId) {
        NewsArticle article = findArticle(articleId);
        ensureAccessible(userId, article);
        SavedArticle saved = savedArticles.findByUserIdAndArticleId(userId, articleId).orElseGet(() -> {
            SavedArticle value = new SavedArticle();
            value.setUserId(userId);
            value.setArticleId(articleId);
            value.setSavedAt(Instant.now());
            return savedArticles.save(value);
        });
        return toSavedItem(article, saved, Instant.now(), customNames(subscriptions.findByUserId(userId)),
                preferences.tuning(userId));
    }

    /** Видаляє матеріал із вибраного; повторне видалення не створює помилки. */
    public void unsave(Long userId, String articleId) {
        savedArticles.findByUserIdAndArticleId(userId, articleId).ifPresent(savedArticles::delete);
    }

    /** Сторінка архіву «Вибране»; записи без відповідної новини пропускаються. */
    public PageResponse<SavedItem> saved(Long userId, int page, int size) {
        validatePaging(page, size);
        Instant now = Instant.now();
        FeedTuning tuning = preferences.tuning(userId);
        Map<Long, String> names = customNames(subscriptions.findByUserId(userId));
        List<SavedItem> items = new ArrayList<>();
        for (SavedArticle saved : savedArticles.findByUserIdOrderBySavedAtDesc(userId)) {
            articles.findById(saved.getArticleId()).ifPresent(article ->
                    items.add(toSavedItem(article, saved, now, names, tuning)));
        }
        long total = items.size();
        int from = pageStart(page, size, total);
        int to = Math.min(from + size, items.size());
        return page(items.subList(from, to), page, size, total);
    }

    /** Семиденна статистика персональної стрічки. GET детальної картки фіксує перегляд. */
    public FeedStats stats(Long userId) {
        Instant now = Instant.now();
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        LocalDate fromDate = today.minusDays(6);
        Instant from = fromDate.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = now;

        Map<LocalDate, Long> reads = new HashMap<>();
        for (ArticleReadEvent event : readEvents.findByUserIdAndReadAtGreaterThanEqualAndReadAtLessThan(userId, from, to)) {
            if (event.getReadAt() != null) {
                LocalDate date = LocalDate.ofInstant(event.getReadAt(), ZoneOffset.UTC);
                reads.merge(date, 1L, Long::sum);
            }
        }

        Set<Long> sourceIds = activeSubscriptions(userId).stream()
                .map(s -> s.getSource().getId()).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<LocalDate, Long> incoming = new HashMap<>();
        if (!sourceIds.isEmpty()) {
            for (NewsArticle article : articles.findBySourceIdInAndParsedAtGreaterThanEqualAndParsedAtLessThan(
                    sourceIds, from, to)) {
                if (article.getParsedAt() != null) {
                    LocalDate date = LocalDate.ofInstant(article.getParsedAt(), ZoneOffset.UTC);
                    incoming.merge(date, 1L, Long::sum);
                }
            }
        }

        List<DailyStats> days = new ArrayList<>(7);
        long totalReads = 0;
        long totalIncoming = 0;
        for (int i = 0; i < 7; i++) {
            LocalDate date = fromDate.plusDays(i);
            long dailyReads = reads.getOrDefault(date, 0L);
            long dailyIncoming = incoming.getOrDefault(date, 0L);
            totalReads += dailyReads;
            totalIncoming += dailyIncoming;
            days.add(new DailyStats(date, dailyReads, dailyIncoming));
        }
        return new FeedStats(fromDate, today, totalReads, totalIncoming, days);
    }

    private List<UserSubscription> activeSubscriptions(Long userId) {
        return subscriptions.findByUserId(userId).stream()
                .filter(s -> !s.isMuted() && s.getSource() != null)
                .toList();
    }

    private void ensureAccessible(Long userId, NewsArticle article) {
        boolean subscribed = activeSubscriptions(userId).stream()
                .anyMatch(s -> Objects.equals(s.getSource().getId(), article.getSourceId()));
        boolean saved = savedArticles.findByUserIdAndArticleId(userId, article.getId()).isPresent();
        if (!subscribed && !saved) {
            // Не розкриваємо існування новин з чужих підписок.
            throw new ApiException(HttpStatus.NOT_FOUND, "Новину не знайдено");
        }
    }

    private NewsArticle findArticle(String articleId) {
        return articles.findById(articleId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Новину не знайдено"));
    }

    /** sourceId → особиста назва підписки (лише ті, де вона задана). */
    private static Map<Long, String> customNames(Collection<UserSubscription> subs) {
        Map<Long, String> names = new HashMap<>();
        for (UserSubscription s : subs) {
            if (s.getSource() != null && s.getCustomName() != null && !s.getCustomName().isBlank()) {
                names.put(s.getSource().getId(), s.getCustomName());
            }
        }
        return names;
    }

    /** Особиста назва джерела, якщо користувач її задав, інакше денормалізована назва з новини. */
    private static String displayName(NewsArticle a, Map<Long, String> names) {
        return names.getOrDefault(a.getSourceId(), a.getSourceTitle());
    }

    private FeedItem toFeedItem(NewsArticle a, boolean hideDuplicates, Map<Long, String> names) {
        return new FeedItem(a.getId(), a.getSourceId(), displayName(a, names), a.getOriginalUrl(),
                preview(a.getContent()), a.getPublishedAt(), safeList(a.getMediaUrls()),
                a.getRelevanceScore(), a.getClusterId(),
                hideDuplicates && a.isPrimaryInCluster() ? Math.max(0, a.getDuplicateCount()) : 0,
                a.isPrimaryInCluster());
    }

    private SavedItem toSavedItem(NewsArticle article, SavedArticle saved, Instant now,
                                  Map<Long, String> names, FeedTuning tuning) {
        return new SavedItem(article.getId(), displayName(article, names), article.getOriginalUrl(),
                preview(article.getContent()), article.getPublishedAt(), saved.getSavedAt(),
                score(article, now, tuning), Math.max(0, article.getDuplicateCount()));
    }

    /** Рейтинг з особистими {@code G} і {@code α} (без множників джерел і ключових слів). */
    private double score(NewsArticle article, Instant now, FeedTuning tuning) {
        return article.getPublishedAt() == null ? 0.0
                : ranking.calculateScore(article, now, tuning.gravity(), tuning.clusterWeight());
    }

    /** sourceId → особистий множник підписки (лише відмінні від 1.0). */
    private static Map<Long, Double> sourceBoosts(Collection<UserSubscription> subs) {
        Map<Long, Double> boosts = new HashMap<>();
        for (UserSubscription s : subs) {
            if (s.getSource() != null && s.getSource().getId() != null && s.getBoost() != 1.0) {
                boosts.put(s.getSource().getId(), s.getBoost());
            }
        }
        return boosts;
    }

    private static String preview(String text) {
        if (text == null) return "";
        String normalized = text.replaceAll("\\s+", " ").trim();
        return normalized.length() <= PREVIEW_LENGTH
                ? normalized : normalized.substring(0, PREVIEW_LENGTH) + "…";
    }

    private static List<String> safeList(List<String> values) {
        return values == null ? List.of() : List.copyOf(values);
    }

    private static void validatePaging(int page, int size) {
        if (page < 0) throw new ApiException(HttpStatus.BAD_REQUEST, "page не може бути від'ємним");
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "size має бути в межах 1..100");
        }
    }

    private static int pageStart(int page, int size, long total) {
        return (int) Math.min((long) page * size, total);
    }

    private static <T> PageResponse<T> page(List<T> content, int page, int size, long total) {
        int pages = total == 0 ? 0 : (int) ((total + size - 1) / size);
        return new PageResponse<>(content, page, size, total, pages, page + 1 < pages);
    }

    private static <T> PageResponse<T> emptyPage(int page, int size) {
        return page(List.of(), page, size, 0);
    }
}
