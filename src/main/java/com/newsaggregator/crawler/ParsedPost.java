package com.newsaggregator.crawler;

import java.time.Instant;
import java.util.List;

/** Результат парсингу одного допису. */
public record ParsedPost(String externalId, String url, String content, List<String> media, Instant publishedAt) {}
