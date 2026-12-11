package com.newsaggregator.crawler;

import java.io.IOException;
import java.net.URI;
import java.util.List;

/** Стратегія парсингу платформи. Порядок задається {@code @Order}. */
public interface SocialMediaParser {
    boolean supports(URI uri);
    String platform();
    List<ParsedPost> parse(URI uri) throws IOException;
}
