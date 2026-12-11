package com.newsaggregator.domain.document;

import java.time.Instant;
import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/** Новина, збережена користувачем. */
@Document("saved_articles")
@CompoundIndex(name = "user_article_uq", def = "{'userId': 1, 'articleId': 1}", unique = true)
@Getter @Setter @NoArgsConstructor
public class SavedArticle {
    /** Ідентифікатор документа. */
    @Id private String id;
    /** ID користувача в PostgreSQL. */
    private Long userId;
    /** ID новини в MongoDB. */
    private String articleId;
    /** Час збереження. */
    private Instant savedAt;
}
