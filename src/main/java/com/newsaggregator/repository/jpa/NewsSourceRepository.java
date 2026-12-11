package com.newsaggregator.repository.jpa;

import org.springframework.data.jpa.repository.JpaRepository;
import com.newsaggregator.domain.entity.*;
import java.util.*;

/** Доступ до даних {@link NewsSource}. */
public interface NewsSourceRepository extends JpaRepository<NewsSource, Long> {
    Optional<NewsSource> findByUrl(String url);

    /** Джерела, що мають хоча б одного підписника. */
    @org.springframework.data.jpa.repository.Query("select distinct s.source.id from UserSubscription s")
    List<Long> findSubscribedIds();
}
