package com.newsaggregator.controller;

import com.newsaggregator.controller.dto.FeedDtos.*;
import com.newsaggregator.service.NewsFeedService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Персоналізована стрічка, повні картки новин, вибране та статистика читання. */
@RestController
@RequestMapping("/api/feed")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearer")
public class NewsFeedController {
    private final NewsFeedService feed;

    /**
     * Стрічка активних (не muted) підписок. За замовчуванням дублікати приховані,
     * а hiddenDuplicateCount показує кількість матеріалів, згорнутих у кластер.
     */
    @GetMapping
    public PageResponse<FeedItem> getFeed(
            @AuthenticationPrincipal Long userId,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "168") int hoursAgo,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "false") boolean showDuplicates,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return feed.feed(userId, category, hoursAgo, search, showDuplicates, page, size);
    }

    /** Повна картка новини; звернення також реєструється як перегляд. */
    @GetMapping("/{articleId}")
    public ArticleDetails getArticle(@AuthenticationPrincipal Long userId,
                                     @PathVariable String articleId) {
        return feed.details(userId, articleId);
    }

    /** Додати новину у «Вибране»; повторний виклик безпечний. */
    @PostMapping("/{articleId}/save")
    @ResponseStatus(HttpStatus.CREATED)
    public SavedItem save(@AuthenticationPrincipal Long userId, @PathVariable String articleId) {
        return feed.save(userId, articleId);
    }

    /** Видалити новину з «Вибраного». */
    @DeleteMapping("/{articleId}/save")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsave(@AuthenticationPrincipal Long userId, @PathVariable String articleId) {
        feed.unsave(userId, articleId);
    }

    /** Архів збережених новин. */
    @GetMapping("/saved")
    public PageResponse<SavedItem> getSaved(
            @AuthenticationPrincipal Long userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return feed.saved(userId, page, size);
    }

    /** Щоденна кількість переглядів і надходжень за останні сім днів (UTC). */
    @GetMapping("/stats")
    public FeedStats getStats(@AuthenticationPrincipal Long userId) {
        return feed.stats(userId);
    }
}
