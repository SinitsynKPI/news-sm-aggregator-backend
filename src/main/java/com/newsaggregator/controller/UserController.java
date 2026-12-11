package com.newsaggregator.controller;

import com.newsaggregator.controller.dto.Dtos.*;
import com.newsaggregator.controller.dto.PreferencesDtos.*;
import com.newsaggregator.service.FeedPreferencesService;
import com.newsaggregator.service.UserService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Профіль поточного користувача. */
@RestController
@RequestMapping("/api/users/me")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearer")
public class UserController {
    private final UserService users;
    private final FeedPreferencesService preferences;

    /** Отримати профіль. */
    @GetMapping
    public Profile get(@AuthenticationPrincipal Long id) { return users.get(id); }
    /** Оновити профіль. */
    @PutMapping
    public Profile update(@AuthenticationPrincipal Long id, @Valid @RequestBody UpdateProfile r) {
        return users.update(id, r);
    }
    /** Змінити пароль. */
    @PutMapping("/password") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void password(@AuthenticationPrincipal Long id, @Valid @RequestBody ChangePassword r) {
        users.changePassword(id, r);
    }
    /** Налаштування стрічки («Feed Tuning»): збережені або типові значення. */
    @GetMapping("/preferences")
    public PreferencesView preferences(@AuthenticationPrincipal Long id) { return preferences.get(id); }
    /** Зберегти налаштування стрічки; діють одразу для наступного запиту {@code /api/feed}. */
    @PutMapping("/preferences")
    public PreferencesView updatePreferences(@AuthenticationPrincipal Long id,
                                             @Valid @RequestBody UpdatePreferences r) {
        return preferences.update(id, r);
    }
    /** Скинути налаштування стрічки до типових (разом із пріоритетами джерел). */
    @DeleteMapping("/preferences")
    public PreferencesView resetPreferences(@AuthenticationPrincipal Long id) { return preferences.reset(id); }
    /** Видалити акаунт (потрібен пароль). */
    @DeleteMapping @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Long id, @Valid @RequestBody DeleteAccount r) {
        users.delete(id, r.password());
    }
}
