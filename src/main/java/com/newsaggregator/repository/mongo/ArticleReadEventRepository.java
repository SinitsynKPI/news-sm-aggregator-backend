
package com.newsaggregator.repository.mongo;

import com.newsaggregator.domain.document.ArticleReadEvent;
import java.time.Instant;
import java.util.List;

import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

/** Доступ до журналу переглядів новин. */
public interface ArticleReadEventRepository
        extends MongoRepository<ArticleReadEvent, String> {

    @Query("{ 'userId': ?0, 'readAt': { '$gte': ?1, '$lt': ?2 } }")
    List<ArticleReadEvent> findByUserIdAndReadAtGreaterThanEqualAndReadAtLessThan(
            Long userId,
            Instant from,
            Instant to
    );

    /** Видаляє події читання після видалення облікового запису. */
    void deleteByUserId(Long userId);
}
