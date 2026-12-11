package com.newsaggregator.repository.jpa;

import org.springframework.data.jpa.repository.JpaRepository;
import com.newsaggregator.domain.entity.*;
import java.util.*;

/** Доступ до даних {@link UserSubscription}. */
public interface UserSubscriptionRepository extends JpaRepository<UserSubscription, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "source")
    List<UserSubscription> findByUserId(Long userId);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "source")
    Optional<UserSubscription> findByUserIdAndSourceId(Long userId, Long sourceId);

    /** Видаляє всі підписки на джерело (глобальне видалення джерела адміністратором). */
    void deleteBySourceId(Long sourceId);

    /** Видаляє дані користувача. */
    void deleteByUserId(Long userId);
}
