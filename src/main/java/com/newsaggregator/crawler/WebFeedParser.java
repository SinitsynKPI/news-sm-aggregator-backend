package com.newsaggregator.crawler;

import java.io.IOException;
import java.net.URI;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Універсальний парсер: RSS/Atom, а за їх відсутності OpenGraph. */
@Component
@Order(100)
@RequiredArgsConstructor
public class WebFeedParser implements SocialMediaParser {
    private final SafeFetcher fetcher;

    @Override public boolean supports(URI u) { return true; }
    @Override public String platform() { return "WEB"; }

    @Override
    public List<ParsedPost> parse(URI uri) throws IOException {
        Document doc = fetcher.fetch(uri);
        Element alternate = doc.selectFirst("link[rel=alternate][type~=(rss|atom)\\+xml]");
        if (alternate != null) doc = fetcher.fetch(URI.create(alternate.absUrl("href")));

        List<ParsedPost> posts = new ArrayList<>();
        for (Element item : doc.select("item, entry")) {
            Element link = item.selectFirst("link");
            if (link == null) continue;
            String url = link.hasAttr("href") ? link.absUrl("href") : link.text();
            String id = first(item, "guid, id");
            String body = Jsoup.parse(first(item, "title") + " " + first(item, "description, summary, content")).text();
            posts.add(new ParsedPost(id.isBlank() ? url : id, url, body,
                    item.select("enclosure[url]").eachAttr("url"), date(first(item, "pubDate, published, updated"))));
        }
        if (!posts.isEmpty()) return posts;

        String title = meta(doc, "og:title");
        if (title.isBlank()) return posts;
        String body = title + " " + meta(doc, "og:description");
        String image = meta(doc, "og:image");
        return List.of(new ParsedPost(Integer.toHexString((uri + body).hashCode()), uri.toString(), body,
                image.isBlank() ? List.of() : List.of(image), Instant.now()));
    }

    private static String first(Element e, String css) {
        Element x = e.selectFirst(css);
        return x == null ? "" : x.text();
    }

    private static String meta(Document d, String property) {
        return d.select("meta[property=" + property + "]").attr("content");
    }

    private static Instant date(String s) {
        for (DateTimeFormatter f : List.of(DateTimeFormatter.RFC_1123_DATE_TIME, DateTimeFormatter.ISO_OFFSET_DATE_TIME)) {
            try { return OffsetDateTime.parse(s, f).toInstant(); } catch (RuntimeException ignored) { }
        }
        return Instant.now();
    }
}
