package com.newsaggregator.service;

import com.newsaggregator.domain.document.*;
import com.newsaggregator.repository.jpa.NewsSourceRepository;
import java.time.*;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Періодичне опитування та очищення. */
@Slf4j
@Component
@RequiredArgsConstructor
public class CrawlScheduler {
    private final NewsSourceRepository sources;
    private final CrawlerService crawler;
    private final MongoTemplate mongo;

    /** Ставить у чергу всі джерела з підписниками (також повторює недоступні). */
    @Scheduled(fixedDelayString = "${app.crawler.delay:PT15M}", initialDelayString = "PT30S")
    public void crawlAll() {
        for (Long id : sources.findSubscribedIds()) {
            try {
                crawler.crawlAsync(id);
            } catch (TaskRejectedException e) {
                log.warn("Черга переповнена, джерело {} пропущено", id);
            }
        }
    }

    /** Щодня видаляє незбережені новини, старші за 30 днів. */
    @Scheduled(cron = "0 0 3 * * *")
    public void cleanup() {
        List<String> saved = mongo.findDistinct(new Query(), "articleId", SavedArticle.class, String.class);
        Query old = Query.query(Criteria.where("publishedAt").lt(Instant.now().minus(Duration.ofDays(30)))
                .and("id").nin(saved));
        log.info("Видалено старих новин: {}", mongo.remove(old, NewsArticle.class).getDeletedCount());
    }
}
