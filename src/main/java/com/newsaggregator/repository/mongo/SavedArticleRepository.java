package com.newsaggregator.repository.mongo;

import org.springframework.data.mongodb.repository.MongoRepository;
import com.newsaggregator.domain.document.*;
import java.util.*;

/** Доступ до даних {@link SavedArticle}. */
public interface SavedArticleRepository extends MongoRepository<SavedArticle, String> {
    List<SavedArticle> findByUserId(Long userId);

    List<SavedArticle> findByUserIdOrderBySavedAtDesc(Long userId);

    Optional<SavedArticle> findByUserIdAndArticleId(Long userId, String articleId);

    /** Видаляє дані користувача. */
    void deleteByUserId(Long userId);
}
