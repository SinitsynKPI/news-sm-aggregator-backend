package com.newsaggregator.domain.document;

import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Подія перегляду новини користувачем; використовується для статистики читання. */
@Document("article_read_events")
@Getter
@Setter
@NoArgsConstructor
public class ArticleReadEvent {
    @Id
    private String id;

    @Indexed
    private Long userId;

    private String articleId;

    @Indexed
    private Instant readAt;
}
