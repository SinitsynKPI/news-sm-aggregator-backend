
package com.newsaggregator.repository.mongo;

import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import com.newsaggregator.domain.document.*;

import java.time.Instant;
import java.util.*;

 /**
  * Доступ до даних NewsArticle.
  */
public interface NewsArticleRepository extends MongoRepository<NewsArticle, String> {

    Optional<NewsArticle> findBySourceIdAndExternalPostId(
            Long sourceId,
            String externalPostId
    );

    /** Головні статті кластерів, опубліковані не раніше since. */
    @Query("{ 'isPrimaryInCluster': true, 'publishedAt': { '$gte': ?0 } }")
    List<NewsArticle> findPrimaryPublishedSince(Instant since);

    /** Усі матеріали одного кластера, включно з оригіналом і дублікатами. */
    List<NewsArticle> findByClusterIdOrderByPublishedAtAsc(String clusterId);

    /** Новини з підписок користувача за заданий часовий інтервал. */
    @Query("{ 'sourceId': { '$in': ?0 }, 'parsedAt': { '$gte': ?1, '$lt': ?2 } }")
    List<NewsArticle> findBySourceIdInAndParsedAtGreaterThanEqualAndParsedAtLessThan(
            Collection<Long> sourceIds,
            Instant from,
            Instant to
    );
}
