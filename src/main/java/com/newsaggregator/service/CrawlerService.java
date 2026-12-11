package com.newsaggregator.service;

import com.newsaggregator.crawler.*;
import com.newsaggregator.domain.document.NewsArticle;
import com.newsaggregator.domain.entity.NewsSource;
import com.newsaggregator.domain.enums.SourceStatus;
import com.newsaggregator.intelligence.SimilarityEngine;
import com.newsaggregator.repository.jpa.NewsSourceRepository;
import com.newsaggregator.repository.mongo.NewsArticleRepository;
import java.net.URI;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/** Асинхронний збір новин з ізоляцією помилок кожного джерела. */
@Slf4j
@Service
@RequiredArgsConstructor
public class CrawlerService {
    private final NewsSourceRepository sources;
    private final NewsArticleRepository articles;
    private final List<SocialMediaParser> parsers;
    private final SimilarityEngine similarity;
    private final Set<Long> running = ConcurrentHashMap.newKeySet();

    /** Вибирає стратегію для URL. */
    public SocialMediaParser parserFor(URI uri) {
        return parsers.stream().filter(p -> p.supports(uri)).findFirst().orElseThrow();
    }

    /** Опитує одне джерело; паралельні запуски того самого джерела пропускаються. */
    @Async("crawlerExecutor")
    public void crawlAsync(Long sourceId) {
        if (!running.add(sourceId)) return;
        try {
            sources.findById(sourceId).ifPresent(this::crawl);
        } finally {
            running.remove(sourceId);
        }
    }

    private void crawl(NewsSource source) {
        try {
            URI uri = URI.create(source.getUrl());
            List<ParsedPost> posts = parserFor(uri).parse(uri);
            if (posts.isEmpty()) throw new IllegalStateException("Дописів не знайдено (можливо, змінилася верстка)");
            Instant cutoff = Instant.now().minus(Duration.ofDays(30));
            posts.stream().filter(p -> p.publishedAt().isAfter(cutoff)).forEach(p -> save(source, p));
            source.setStatus(SourceStatus.ACTIVE);
            source.setErrorMessage(null);
        } catch (Exception e) {
            log.warn("Помилка джерела id={} url={}", source.getId(), source.getUrl(), e);
            source.setStatus(SourceStatus.UNAVAILABLE);
            source.setParseErrorCount(source.getParseErrorCount() + 1);
            String msg = e.getClass().getSimpleName() + ": " + e.getMessage();
            source.setErrorMessage(msg.length() > 1000 ? msg.substring(0, 1000) : msg);
        }
        source.setLastParsedAt(Instant.now());
        // Джерело могли видалити під час збору: save() створило б його знову як новий запис.
        if (sources.existsById(source.getId())) sources.save(source);
    }

    private void save(NewsSource source, ParsedPost p) {
        if (articles.findBySourceIdAndExternalPostId(source.getId(), p.externalId()).isPresent()) return;
        NewsArticle a = new NewsArticle();
        a.setSourceId(source.getId());
        a.setSourceTitle(source.getTitle());
        a.setExternalPostId(p.externalId());
        a.setOriginalUrl(p.url());
        a.setContent(p.content());
        a.setMediaUrls(p.media());
        a.setPublishedAt(p.publishedAt());
        a.setParsedAt(Instant.now());
        try {
            similarity.processNewArticle(a);
        } catch (DuplicateKeyException ignored) {
            // уже збережено іншим процесом
        }
    }
}
