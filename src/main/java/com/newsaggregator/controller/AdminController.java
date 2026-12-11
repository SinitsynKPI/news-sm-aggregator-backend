package com.newsaggregator.controller;

import com.newsaggregator.controller.dto.AdminDtos.*;
import com.newsaggregator.service.AdminService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Адміністративний API моніторингу парсерів і керування обліковими записами. */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearer")
public class AdminController {
    private final AdminService admin;

    /** Стан кожного джерела, включно з накопиченою кількістю помилок і останньою помилкою. */
    @GetMapping("/parsers/status")
    public List<ParserStatus> parserStatuses() {
        return admin.parserStatuses();
    }

    /** Примусовий повторний запуск збору для всіх джерел, що мають підписників. */
    @PostMapping("/parsers/trigger")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public CrawlTriggerResult triggerParsers() {
        return admin.triggerCrawl();
    }

    /** Список користувачів без паролів, OTP та інших секретних полів. */
    @GetMapping("/users")
    public List<AdminUser> users() {
        return admin.users();
    }

    /**
     * Змінити статус користувача: ACTIVE — активувати/розблокувати,
     * BLOCKED — заблокувати, DELETED — видалити акаунт разом із залежними даними.
     */
    @PatchMapping("/users/{id}/status")
    public UserStatusResult updateUserStatus(@PathVariable Long id,
                                             @Valid @RequestBody UserStatusUpdate request) {
        return admin.updateUserStatus(id, request.status());
    }

    /** Додаткова RESTful форма фізичного видалення облікового запису. */
    @DeleteMapping("/users/{id}")
    @ResponseStatus(HttpStatus.OK)
    public UserStatusResult deleteUser(@PathVariable Long id) {
        return admin.deleteUser(id);
    }
}
