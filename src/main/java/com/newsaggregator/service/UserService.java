package com.newsaggregator.service;

import com.newsaggregator.controller.dto.Dtos.*;
import com.newsaggregator.domain.entity.User;
import com.newsaggregator.exception.ApiException;
import com.newsaggregator.repository.jpa.*;
import com.newsaggregator.repository.mongo.SavedArticleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Керування власним профілем. */
@Service
@RequiredArgsConstructor
@Transactional
public class UserService {
    private final UserRepository users;
    private final UserSubscriptionRepository subscriptions;
    private final UserFeedPreferencesRepository preferences;
    private final SavedArticleRepository saved;
    private final PasswordEncoder encoder;

    public Profile get(Long id) { return Profile.of(find(id)); }

    public Profile update(Long id, UpdateProfile r) {
        User u = find(id);
        u.setFullName(r.fullName());
        u.setBio(r.bio());
        return Profile.of(u);
    }

    /** Змінює пароль і відкликає всі токени. */
    public void changePassword(Long id, ChangePassword r) {
        User u = verified(id, r.currentPassword());
        u.setPasswordHash(encoder.encode(r.newPassword()));
        u.setTokenVersion(u.getTokenVersion() + 1);
    }

    /** Видаляє акаунт і пов'язані дані (MongoDB не входить у JPA-транзакцію). */
    public void delete(Long id, String password) {
        User u = verified(id, password);
        saved.deleteByUserId(id);
        subscriptions.deleteByUserId(id);
        preferences.deleteByUserId(id);
        users.delete(u);
    }

    private User verified(Long id, String password) {
        User u = find(id);
        if (!encoder.matches(password, u.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Невірний поточний пароль");
        }
        return u;
    }

    private User find(Long id) {
        return users.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));
    }
}
