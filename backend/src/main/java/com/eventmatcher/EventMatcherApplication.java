package com.eventmatcher;

import com.eventmatcher.feed.FeedLoader;
import com.eventmatcher.matching.EventMatcher;
import com.eventmatcher.matching.Report;

import java.nio.file.Path;
import java.util.Arrays;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** With --report: prints the match result as plain text and exits, without starting the web server or the database. */
@SpringBootApplication
public class EventMatcherApplication {

    public static void main(String[] args) throws Exception {
        if (Arrays.asList(args).contains("--report")) {
            String dir = Arrays.stream(args).filter(a -> a.startsWith("--matcher.data-dir="))
                    .map(a -> a.substring("--matcher.data-dir=".length())).findFirst().orElse("../data");
            System.out.print(Report.render(EventMatcher.match(FeedLoader.loadAll(Path.of(dir)))));
            return;
        }
        SpringApplication app = new SpringApplication(EventMatcherApplication.class);
        app.setWebApplicationType(WebApplicationType.SERVLET);
        app.run(args);
    }
}
