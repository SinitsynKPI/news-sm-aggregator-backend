package com.newsaggregator.controller.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** DTO персоналізованої стрічки, детального перегляду та статистики. */
public final class FeedDtos {
    private FeedDtos() {}

    public record PageResponse<T>(List<T> content, int page, int size,
                                  long totalElements, int totalPages, boolean hasNext) {}

    /** Елемент стрічки; hiddenDuplicateCount повідомляє про приховані дописи кластера. */
    public record FeedItem(String id, Long sourceId, String sourceTitle,
                            String originalUrl, String contentPreview,
                            Instant publishedAt, List<String> mediaUrls,
                            double relevanceScore, String clusterId,
                            int hiddenDuplicateCount, boolean primaryInCluster) {}

    public record DuplicateSource(String articleId, String sourceTitle,
                                  String originalUrl, Instant publishedAt) {}

    /** Повний текст і всі доступні посилання на матеріали кластера. */
    public record ArticleDetails(String id, Long sourceId, String sourceTitle,
                                 String externalPostId, String originalUrl,
                                 String content, List<String> mediaUrls,
                                 Instant publishedAt, Instant parsedAt,
                                 String clusterId, int duplicateCount,
                                 double relevanceScore,
                                 List<DuplicateSource> duplicateSources) {}

    public record SavedItem(String articleId, String sourceTitle, String originalUrl,
                            String contentPreview, Instant publishedAt,
                            Instant savedAt, double relevanceScore,
                            int duplicateCount) {}

    public record DailyStats(LocalDate date, long reads, long incoming) {}

    public record FeedStats(LocalDate from, LocalDate to,
                            long totalReads, long totalIncoming,
                            List<DailyStats> days) {}
}
