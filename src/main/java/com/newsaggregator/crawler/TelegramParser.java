package com.newsaggregator.crawler;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.*;
import lombok.RequiredArgsConstructor;
import org.jsoup.nodes.Element;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Публічні веб-версії Telegram-каналів ({@code t.me/s/...}). */
@Component
@Order(1)
@RequiredArgsConstructor
public class TelegramParser implements SocialMediaParser {
    private static final Pattern BG = Pattern.compile("background-image:url\\('([^']+)'\\)");
    private final SafeFetcher fetcher;

    @Override public boolean supports(URI u) { return "t.me".equalsIgnoreCase(u.getHost()); }
    @Override public String platform() { return "TELEGRAM"; }

    @Override
    public List<ParsedPost> parse(URI uri) throws IOException {
        List<ParsedPost> posts = new ArrayList<>();
        for (Element m : fetcher.fetch(uri).select(".tgme_widget_message[data-post]")) {
            Element time = m.selectFirst(".tgme_widget_message_date time[datetime]");
            if (time == null) continue;
            List<String> media = new ArrayList<>();
            m.select(".tgme_widget_message_photo_wrap").forEach(p -> {
                Matcher x = BG.matcher(p.attr("style"));
                if (x.find()) media.add(x.group(1));
            });
            m.select("video[src]").forEach(v -> media.add(v.absUrl("src")));
            Element text = m.selectFirst(".tgme_widget_message_text.js-message_text");
            if (text == null && media.isEmpty()) continue;
            String id = m.attr("data-post");
            Instant published;
            try {
                published = OffsetDateTime.parse(time.attr("datetime")).toInstant();
            } catch (DateTimeParseException e) {
                continue; // пошкоджений допис пропускаємо, решту каналу обробляємо
            }
            posts.add(new ParsedPost(id, "https://t.me/" + id, text == null ? "" : text.text(),
                    media, published));
        }
        return posts;
    }
}
