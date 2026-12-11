package com.newsaggregator.repository.jpa;

import org.springframework.data.jpa.repository.JpaRepository;
import com.newsaggregator.domain.entity.*;
import java.util.*;

/** Доступ до даних {@link UserFeedPreferences}. */
public interface UserFeedPreferencesRepository extends JpaRepository<UserFeedPreferences, Long> {
    Optional<UserFeedPreferences> findByUserId(Long userId);

    /** Видаляє дані користувача. */
    void deleteByUserId(Long userId);
}
