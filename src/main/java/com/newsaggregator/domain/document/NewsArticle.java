package com.newsaggregator.domain.document;

import java.time.Instant;
import java.util.*;
import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.*;
import org.springframework.data.mongodb.core.mapping.Document;

/** Новина, отримана з джерела, та дані її кластеризації. */
@Document("news_articles")
@CompoundIndex(name = "source_post_uq", def = "{'sourceId': 1, 'externalPostId': 1}", unique = true)
@Getter @Setter @NoArgsConstructor
public class NewsArticle {
    /** Ідентифікатор документа. */
    @Id private String id;
    /** ID джерела в PostgreSQL; використовується як перший фільтр персональної стрічки. */
    @Indexed private Long sourceId;
    /** Назва джерела (денормалізована). */
    private String sourceTitle;
    /** ID допису на платформі. */
    private String externalPostId;
    /** Посилання на оригінал. */
    private String originalUrl;
    /** Текст новини. */
    private String content;
    /** Посилання на медіа. */
    private List<String> mediaUrls = new ArrayList<>();
    /** Час публікації. */
    @Indexed private Instant publishedAt;
    /** Час парсингу; використовується для графіка надходження новин. */
    @Indexed private Instant parsedAt;
    /** Нормалізовані токени для коефіцієнта Жаккара. */
    private Set<String> tokensSet = new HashSet<>();
    /** ID кластера дублікатів. */
    @Indexed private String clusterId;
    /** Чи є новина головною в кластері. */
    private boolean isPrimaryInCluster;
    /** Кількість дублікатів. */
    private int duplicateCount;
    /** Оцінка релевантності. */
    private double relevanceScore;
}
