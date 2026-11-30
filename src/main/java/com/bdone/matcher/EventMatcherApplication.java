package com.bdone.matcher;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;

@SpringBootApplication
public class EventMatcherApplication {

    public static void main(String[] args) {
        SpringApplication.run(EventMatcherApplication.class, args);
    }

    /** Feeds are read once at startup; the data is a fixed snapshot for this exercise. */
    @Bean
    MatchResult matchResult(@Value("${matcher.data-dir:data}") String dataDir) {
        return new EventMatcher(Catalog.defaults()).match(FeedLoader.loadAll(Path.of(dataDir)));
    }

    @Bean
    CommandLineRunner printReport(MatchResult result) {
        return args -> System.out.println(Report.render(result));
    }

    @RestController
    static class EventsController {
        private final MatchResult result;

        EventsController(MatchResult result) {
            this.result = result;
        }

        @GetMapping("/api/events")
        MatchResult events() {
            return result;
        }

        @GetMapping("/api/review")
        Object review() {
            return result.reviewQueue();
        }
    }
}
