package com.eventmatcher.controller;

import com.eventmatcher.feed.FeedLoader;
import com.eventmatcher.matching.EventMatcher;
import com.eventmatcher.service.MatchService;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class EventsController {
    private final MatchService matchService;

    EventsController(MatchService matchService) {
        this.matchService = matchService;
    }

    @GetMapping("/api/feeds")
    List<FeedLoader.RawFeed> feeds() {
        return matchService.feeds();
    }

    @GetMapping("/api/events")
    EventMatcher.Result events() {
        return matchService.run();
    }

    @PostMapping("/api/review/{listingId}")
    EventMatcher.Result decide(@PathVariable String listingId, @RequestBody DecisionRequest body) {
        EventMatcher.Decision.Type type;
        try {
            type = EventMatcher.Decision.Type.valueOf(String.valueOf(body.decision()));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "decision must be MERGE or KEEP_SEPARATE");
        }
        return matchService.decide(listingId, type);
    }

    @DeleteMapping("/api/review/{listingId}")
    EventMatcher.Result undo(@PathVariable String listingId) {
        return matchService.undo(listingId);
    }

    /** Body: {"decision": "CONFIRM"} or {"decision": "REJECT"}. The two events stay separate either way. */
    @PostMapping("/api/links/{postponedListingId}")
    EventMatcher.Result decideLink(@PathVariable String postponedListingId, @RequestBody DecisionRequest body) {
        String d = String.valueOf(body.decision());
        if (!d.equals("CONFIRM") && !d.equals("REJECT")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "decision must be CONFIRM or REJECT");
        }
        return matchService.decideLink(postponedListingId, d.equals("CONFIRM"));
    }

    @DeleteMapping("/api/links/{postponedListingId}")
    EventMatcher.Result undoLink(@PathVariable String postponedListingId) {
        return matchService.undoLink(postponedListingId);
    }

    record DecisionRequest(String decision) {}
}
