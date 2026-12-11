package com.newsaggregator.service;

import com.newsaggregator.controller.SourceController.*;
import com.newsaggregator.crawler.SafeFetcher;
import com.newsaggregator.domain.entity.*;
import com.newsaggregator.exception.ApiException;
import com.newsaggregator.repository.jpa.*;
import com.newsaggregator.domain.document.NewsArticle;
import com.newsaggregator.domain.document.SavedArticle;
import com.newsaggregator.repository.mongo.NewsArticleRepository;
import java.net.URI;
import java.util.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Керування джерелами та підписками користувача. */
@Slf4j
@Service
@RequiredArgsConstructor
public class SourceManager {
    private final NewsSourceRepository sources;
    private final UserSubscriptionRepository subscriptions;
    private final UserRepository users;
    private final CrawlerService crawler;
    private final SafeFetcher fetcher;
    private final NewsArticleRepository articles;
    private final MongoTemplate mongo;

    private static final int MAX_NAME = 255;
    private static final int MAX_CATEGORY = 100;
    private static final int MAX_ICON_URL = 2048;
    private static final int MAX_ICON_BYTES = 100 * 1024;
    private static final Set<String> ICON_MIME = Set.of("png", "jpeg", "webp", "gif");

    /** Підписує на джерело; нове перевіряє, створює й парсить асинхронно. Без довгої транзакції під час HTTP. */
    public SourceView add(Long userId, AddSource request) {
        URI uri = normalize(request.url());
        boolean created = false;
        NewsSource source = sources.findByUrl(uri.toString()).orElse(null);
        if (source == null) {
            try {
                source = create(uri);
                created = true;
            } catch (DataIntegrityViolationException race) {
                // паралельний запит уже створив це джерело (унікальний url)
                source = sources.findByUrl(uri.toString()).orElseThrow(() -> race);
            }
        }
        UserSubscription sub = subscribe(userId, source, request.category());
        if (created) {
            try {
                crawler.crawlAsync(source.getId());
            } catch (TaskRejectedException e) {
                log.warn("Черга збору переповнена, первинний парсинг {} відкладено до планувальника", uri);
            }
        }
        return SourceView.of(sub);
    }

    private UserSubscription subscribe(Long userId, NewsSource source, String category) {
        return subscriptions.findByUserIdAndSourceId(userId, source.getId()).orElseGet(() -> {
            UserSubscription s = new UserSubscription();
            s.setUser(users.getReferenceById(userId));
            s.setSource(source);
            s.setCategory(category);
            try {
                return subscriptions.save(s);
            } catch (DataIntegrityViolationException race) {
                // подвійний клік / паралельний запит: підписка вже є
                return subscriptions.findByUserIdAndSourceId(userId, source.getId()).orElseThrow(() -> race);
            }
        });
    }

    private NewsSource create(URI uri) {
        String title;
        try {
            title = fetcher.fetch(uri).title();
        } catch (Exception e) {
            log.info("Джерело {} недоступне: {}", uri, e.toString());
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Ресурс недоступний або заборонений");
        }
        if (title.isBlank()) title = uri.getHost();
        NewsSource s = new NewsSource();
        s.setUrl(uri.toString());
        s.setTitle(title.substring(0, Math.min(title.length(), 255)));
        s.setPlatform(crawler.parserFor(uri).platform());
        return sources.save(s);
    }

    /** Перевіряє формат і зводить URL до канонічного вигляду. */
    private URI normalize(String raw) {
        try {
            URI u = URI.create(raw.trim()).normalize();
            String scheme = u.getScheme().toLowerCase(Locale.ROOT);
            String host = u.getHost().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) throw new IllegalArgumentException();
            String path = u.getRawPath().replaceAll("/+$", "");
            if (host.equals("t.me")) {
                String channel = path.replaceFirst("^/(s/)?", "").toLowerCase(Locale.ROOT);
                if (!channel.matches("[a-z0-9_]{4,32}")) throw new IllegalArgumentException();
                return URI.create("https://t.me/s/" + channel);
            }
            String query = u.getRawQuery() == null ? "" : "?" + u.getRawQuery();
            String port = u.getPort() == -1 ? "" : ":" + u.getPort();
            return URI.create(scheme + "://" + host + port + path + query);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Некоректний URL");
        }
    }

    public List<SourceView> list(Long userId) {
        return subscriptions.findByUserId(userId).stream().map(SourceView::of).toList();
    }

    @Transactional
    public SourceView toggle(Long userId, Long sourceId) {
        UserSubscription s = find(userId, sourceId);
        s.setMuted(!s.isMuted());
        return SourceView.of(s);
    }

    /**
     * Зберігає особисті назву, іконку й категорію підписки, не чіпаючи спільне джерело. Назва, що збігається
     * з глобальною, не зберігається, щоб подальша зміна глобальної назви доходила до користувача.
     */
    @Transactional
    public SourceView update(Long userId, Long sourceId, UpdateSource r, boolean global) {
        String name = clean(r.name(), MAX_NAME);
        String icon = validIcon(r.iconUrl());
        String category = clean(r.category(), MAX_CATEGORY);
        Optional<UserSubscription> own = subscriptions.findByUserIdAndSourceId(userId, sourceId);

        if (global) {
            NewsSource source = sources.findById(sourceId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Підписку не знайдено"));
            if (name != null && !name.equals(source.getTitle())) {
                source.setTitle(name);
                // назва денормалізована в новинах — оновлюємо, щоб стрічка й пошук бачили нову
                mongo.updateMulti(Query.query(Criteria.where("sourceId").is(sourceId)),
                        Update.update("sourceTitle", name), NewsArticle.class);
            }
            source.setIconUrl(icon);
            own.ifPresent(s -> s.setCategory(category));
            return own.map(SourceView::of).orElseGet(() -> SourceView.global(source));
        }

        UserSubscription sub = own.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Підписку не знайдено"));
        sub.setCustomName(name == null || name.equals(sub.getSource().getTitle()) ? null : name);
        sub.setIconUrl(icon);
        sub.setCategory(category);
        return SourceView.of(sub);
    }

    /**
     * Адміністратор: видаляє джерело, усі підписки на нього та його новини, крім тих, що хтось зберіг
     * у «Вибране» (так само, як щоденне очищення). Кластери, що втратили головну статтю, отримують нову.
     */
    @Transactional
    public void deleteGlobally(Long sourceId) {
        NewsSource source = sources.findById(sourceId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Підписку не знайдено"));
        subscriptions.deleteBySourceId(sourceId);
        sources.delete(source);
        sources.flush();
        removeArticles(sourceId);
    }

    private void removeArticles(Long sourceId) {
        List<String> saved = mongo.findDistinct(new Query(), "articleId", SavedArticle.class, String.class);
        Query doomed = Query.query(Criteria.where("sourceId").is(sourceId).and("id").nin(saved));
        doomed.fields().include("clusterId");
        Set<String> clusters = new HashSet<>();
        for (NewsArticle a : mongo.find(doomed, NewsArticle.class)) {
            if (a.getClusterId() != null) clusters.add(a.getClusterId());
        }
        mongo.remove(Query.query(Criteria.where("sourceId").is(sourceId).and("id").nin(saved)), NewsArticle.class);
        clusters.forEach(this::repairCluster);
    }

    /** Після видалення частини кластера гарантує рівно одну головну статтю та правильний лічильник. */
    private void repairCluster(String clusterId) {
        List<NewsArticle> members = articles.findByClusterIdOrderByPublishedAtAsc(clusterId);
        if (members.isEmpty()) return;
        NewsArticle primary = members.stream().filter(NewsArticle::isPrimaryInCluster).findFirst()
                .orElse(members.get(0));
        primary.setPrimaryInCluster(true);
        primary.setDuplicateCount(members.size() - 1);
        articles.save(primary);
    }

    private static String clean(String raw, int max) {
        if (raw == null) return null;
        String v = raw.trim();
        if (v.isEmpty()) return null;
        if (v.length() > max) throw new ApiException(HttpStatus.BAD_REQUEST, "Помилка валідації");
        return v;
    }

    /** Приймає лише http(s)-посилання або растровий data-URL; SVG і довільні схеми (javascript:) відхиляються. */
    private static String validIcon(String raw) {
        String v = clean(raw, Integer.MAX_VALUE);
        if (v == null) return null;
        if (v.regionMatches(true, 0, "data:", 0, 5)) {
            // data:image/<png|jpeg|webp|gif>;base64,<payload>
            int semi = v.indexOf(";base64,");
            boolean image = semi > 11 && v.regionMatches(true, 0, "data:image/", 0, 11);
            if (!image || !ICON_MIME.contains(v.substring(11, semi).toLowerCase(Locale.ROOT))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Некоректне зображення");
            }
            try {
                byte[] bytes = Base64.getDecoder().decode(v.substring(semi + 8));
                if (bytes.length == 0 || bytes.length > MAX_ICON_BYTES) throw new IllegalArgumentException();
            } catch (IllegalArgumentException e) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Некоректне зображення");
            }
            return v;
        }
        try {
            URI u = URI.create(v);
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            if (v.length() > MAX_ICON_URL || u.getHost() == null || !(scheme.equals("http") || scheme.equals("https"))) {
                throw new IllegalArgumentException();
            }
            return v;
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Некоректне зображення");
        }
    }

    /** Видаляє лише підписку; спільне джерело лишається. */
    public void unsubscribe(Long userId, Long sourceId) {
        subscriptions.delete(find(userId, sourceId));
    }

    private UserSubscription find(Long userId, Long sourceId) {
        return subscriptions.findByUserIdAndSourceId(userId, sourceId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Підписку не знайдено"));
    }
}
