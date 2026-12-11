package com.newsaggregator.service;

import com.newsaggregator.controller.dto.AdminDtos.*;
import com.newsaggregator.domain.entity.NewsSource;
import com.newsaggregator.domain.entity.User;
import com.newsaggregator.domain.enums.UserStatus;
import com.newsaggregator.exception.ApiException;
import com.newsaggregator.repository.jpa.NewsSourceRepository;
import com.newsaggregator.repository.jpa.UserFeedPreferencesRepository;
import com.newsaggregator.repository.jpa.UserRepository;
import com.newsaggregator.repository.jpa.UserSubscriptionRepository;
import com.newsaggregator.repository.mongo.ArticleReadEventRepository;
import com.newsaggregator.repository.mongo.SavedArticleRepository;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Адміністративні операції над джерелами збору та користувачами. */
@Service
@RequiredArgsConstructor
public class AdminService {
    private final NewsSourceRepository sources;
    private final UserRepository users;
    private final UserSubscriptionRepository subscriptions;
    private final UserFeedPreferencesRepository preferences;
    private final SavedArticleRepository savedArticles;
    private final ArticleReadEventRepository readEvents;
    private final CrawlScheduler crawlScheduler;

    public List<ParserStatus> parserStatuses() {
        return sources.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .map(this::toParserStatus)
                .toList();
    }

    /** Ставить у чергу повторний збір для всіх джерел, на які є підписки. */
    public CrawlTriggerResult triggerCrawl() {
        int count = sources.findSubscribedIds().size();
        Instant triggeredAt = Instant.now();
        crawlScheduler.crawlAll();
        return new CrawlTriggerResult(count, triggeredAt,
                "Збір новин запущено для джерел, що мають підписників");
    }

    public List<AdminUser> users() {
        return users.findAll(Sort.by(Sort.Direction.DESC, "createdAt")).stream()
                .map(AdminUser::of)
                .toList();
    }

    /** ACTIVE/BLOCKED змінюють стан; DELETED або DELETE фізично видаляють користувача. */
    @Transactional
    public UserStatusResult updateUserStatus(Long userId, String requestedStatus) {
        if (requestedStatus == null || requestedStatus.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Необхідно вказати status");
        }
        String action = requestedStatus.trim().toUpperCase(Locale.ROOT);
        User user = users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));

        if (action.equals("DELETED") || action.equals("DELETE")) {
            deleteAccount(user);
            return new UserStatusResult(userId, "DELETED", true, "Акаунт і пов'язані дані видалено");
        }

        final UserStatus newStatus;
        if (action.equals("ACTIVE")) {
            newStatus = UserStatus.ACTIVE;
        } else if (action.equals("BLOCKED")) {
            newStatus = UserStatus.BLOCKED;
        } else {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Допустимі значення status: ACTIVE, BLOCKED, DELETED");
        }
        if (user.getStatus() != newStatus) {
            user.setStatus(newStatus);
            // Інкремент версії одразу робить виданi раніше JWT недійсними.
            user.setTokenVersion(user.getTokenVersion() + 1);
        }
        return new UserStatusResult(userId, newStatus.name(), false, "Статус користувача оновлено");
    }

    @Transactional
    public UserStatusResult deleteUser(Long userId) {
        User user = users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));
        deleteAccount(user);
        return new UserStatusResult(userId, "DELETED", true, "Акаунт і пов'язані дані видалено");
    }

    private void deleteAccount(User user) {
        Long userId = user.getId();
        // PostgreSQL: спочатку прибираємо залежні записи, потім обліковий запис.
        subscriptions.deleteByUserId(userId);
        preferences.deleteByUserId(userId);
        // MongoDB зберігає власні дані користувача окремо від JPA-транзакції.
        savedArticles.deleteByUserId(userId);
        readEvents.deleteByUserId(userId);
        users.delete(user);
    }

    private ParserStatus toParserStatus(NewsSource source) {
        return new ParserStatus(source.getId(), source.getTitle(), source.getUrl(), source.getPlatform(),
                source.getStatus() == null ? null : source.getStatus().name(),
                source.getParseErrorCount(), source.getLastParsedAt(), source.getErrorMessage());
    }
}
