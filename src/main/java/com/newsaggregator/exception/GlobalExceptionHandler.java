package com.newsaggregator.exception;

import java.time.Instant;
import java.util.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.mail.MailException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Перетворює винятки на стандартизовані JSON-відповіді. */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    private ResponseEntity<Object> error(HttpStatusCode s, String message) {
        return ResponseEntity.status(s).body(ApiError.of(s.value(), message));
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Object> api(ApiException e) { return error(e.status(), e.getMessage()); }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Object> conflict(Exception e) { return error(HttpStatus.CONFLICT, "Конфлікт даних"); }

    @ExceptionHandler(MailException.class)
    ResponseEntity<Object> mail(Exception e) {
        log.error("Помилка надсилання пошти", e);
        return error(HttpStatus.SERVICE_UNAVAILABLE, "Не вдалося надіслати лист");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception e) {
        log.error("Неочікувана помилка", e);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "Внутрішня помилка сервера");
    }

    /** Помилки валідації з переліком полів. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException e,
            HttpHeaders h, HttpStatusCode s, WebRequest r) {
        Map<String, String> fields = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors().forEach(f -> fields.put(f.getField(), f.getDefaultMessage()));
        return ResponseEntity.status(s).body(new ApiError(Instant.now(), s.value(), "Помилка валідації", fields));
    }

    /** Стандартні помилки Spring MVC у тому самому форматі. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception e, Object body,
            HttpHeaders h, HttpStatusCode s, WebRequest r) {
        return ResponseEntity.status(s).headers(h).body(ApiError.of(s.value(), "Некоректний запит"));
    }
}
