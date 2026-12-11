package com.newsaggregator.controller;

import com.newsaggregator.domain.entity.NewsSource;
import com.newsaggregator.domain.entity.UserSubscription;
import com.newsaggregator.exception.ApiException;
import com.newsaggregator.service.SourceManager;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Джерела поточного користувача; {@code id} — ідентифікатор джерела. */
@RestController
@RequestMapping("/api/sources")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearer")
public class SourceController {
    /** Макс. довжина іконки: data-URL зображення 128×128 займає ~10–30 КБ, запас потрібен для GIF. */
    public static final int MAX_ICON_CHARS = 150_000;

    private final SourceManager manager;

    /** Запит на додавання. */
    public record AddSource(@NotBlank @Size(max = 2000) String url, @Size(max = 100) String category) {}

    /**
     * Повна заміна персоналізованих полів (семантика PUT): порожні {@code name} / {@code iconUrl}
     * скидають перевизначення до значень джерела, порожня {@code category} прибирає категорію.
     * {@code iconUrl} — http(s)-посилання або {@code data:image/(png|jpeg|webp|gif);base64,…}.
     */
    public record UpdateSource(@Size(max = 255) String name,
                               @Size(max = MAX_ICON_CHARS) String iconUrl,
                               @Size(max = 100) String category) {}

    /**
     * Представлення джерела.
     * {@code title} — назва, яку слід показувати (особиста або глобальна), {@code originalTitle} — глобальна,
     * {@code customName} — особисте перевизначення (null, якщо немає), {@code iconUrl} — ефективна іконка,
     * {@code hasCustomIcon} — чи іконка особиста.
     */
    public record SourceView(Long id, String url, String title, String originalTitle, String customName,
                             String iconUrl, boolean hasCustomIcon, String platform, String category,
                             String status, boolean isMuted) {
        public static SourceView of(UserSubscription s) {
            NewsSource n = s.getSource();
            String custom = blankToNull(s.getCustomName());
            String ownIcon = blankToNull(s.getIconUrl());
            return new SourceView(n.getId(), n.getUrl(), custom != null ? custom : n.getTitle(), n.getTitle(),
                    custom, ownIcon != null ? ownIcon : blankToNull(n.getIconUrl()), ownIcon != null,
                    n.getPlatform(), s.getCategory(), n.getStatus().name(), s.isMuted());
        }

        /** Для адміністратора, який редагує джерело, не маючи на нього підписки. */
        public static SourceView global(NewsSource n) {
            return new SourceView(n.getId(), n.getUrl(), n.getTitle(), n.getTitle(), null,
                    blankToNull(n.getIconUrl()), false, n.getPlatform(), null, n.getStatus().name(), false);
        }

        private static String blankToNull(String v) { return v == null || v.isBlank() ? null : v; }
    }

    /** Додати джерело. */
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public SourceView add(@AuthenticationPrincipal Long userId, @Valid @RequestBody AddSource r) {
        return manager.add(userId, r);
    }
    /** Список джерел. */
    @GetMapping
    public List<SourceView> list(@AuthenticationPrincipal Long userId) { return manager.list(userId); }
    /** Увімкнути або вимкнути. */
    @PatchMapping("/{id}/toggle")
    public SourceView toggle(@AuthenticationPrincipal Long userId, @PathVariable Long id) {
        return manager.toggle(userId, id);
    }

    /**
     * Змінити назву, іконку та категорію. За замовчуванням (scope=user) змінюється лише підписка поточного
     * користувача; scope=global (лише ADMIN) змінює назву й іконку самого джерела для всіх, а категорія
     * все одно лишається особистою.
     */
    @PutMapping("/{id}")
    public SourceView update(@AuthenticationPrincipal Long userId, Authentication auth, @PathVariable Long id,
                             @RequestParam(defaultValue = "user") String scope,
                             @Valid @RequestBody UpdateSource r) {
        return manager.update(userId, id, r, global(scope, auth));
    }

    /**
     * Відписатися (scope=user, типово) або — для ADMIN із scope=global — видалити джерело разом
     * з усіма підписками та незбереженими новинами. Відповідь 204 No Content.
     */
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Long userId, Authentication auth, @PathVariable Long id,
                       @RequestParam(defaultValue = "user") String scope) {
        if (global(scope, auth)) manager.deleteGlobally(id);
        else manager.unsubscribe(userId, id);
    }

    /** Розбирає scope; глобальна область доступна лише адміністратору. */
    private static boolean global(String scope, Authentication auth) {
        boolean global = switch (scope.toLowerCase(java.util.Locale.ROOT)) {
            case "user" -> false;
            case "global" -> true;
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "Некоректний запит");
        };
        if (global && auth.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("ROLE_ADMIN"))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Доступ заборонено");
        }
        return global;
    }
}
