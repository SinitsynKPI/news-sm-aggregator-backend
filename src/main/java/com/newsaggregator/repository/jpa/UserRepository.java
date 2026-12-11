package com.newsaggregator.repository.jpa;

import org.springframework.data.jpa.repository.JpaRepository;
import com.newsaggregator.domain.entity.*;
import java.util.*;

/** Доступ до даних {@link User}. */
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);

    /** Читає користувача з блокуванням рядка (захист лічильника спроб OTP). */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from User u where u.email = :email")
    Optional<User> findForUpdate(@org.springframework.data.repository.query.Param("email") String email);
}
