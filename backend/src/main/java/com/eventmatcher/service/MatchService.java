package com.eventmatcher.service;

import com.eventmatcher.feed.FeedLoader;
import com.eventmatcher.matching.EventMatcher;
import com.eventmatcher.repository.MatchRepository;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MatchService {

    private final MatchRepository matchRepository;
    private final Path dataDir;

    public MatchService(MatchRepository matchRepository, @Value("${matcher.data-dir:data}") String dataDir) {
        this.matchRepository = matchRepository;
        this.dataDir = Path.of(dataDir);
    }

    /** Reads the CSV files on every call, so changed feeds show up without a restart. */
    @Transactional
    public EventMatcher.Result run() {
        try {
            var listings = FeedLoader.loadAll(dataDir);
            var result = EventMatcher.match(listings, matchRepository.decisions(), matchRepository.linkDecisions());
            matchRepository.saveRun(listings, result);
            return result;
        } catch (java.io.IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read the feeds in " + dataDir, e);
        }
    }

    public List<FeedLoader.RawFeed> feeds() {
        try {
            return FeedLoader.rawFeeds(dataDir);
        } catch (java.io.IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read the feeds in " + dataDir, e);
        }
    }

    /** Only listings currently in the review queue can be decided, so a human can't create a merge the matcher never suggested. */
    @Transactional
    public EventMatcher.Result decide(String listingId, EventMatcher.Decision.Type type) {
        Optional<EventMatcher.ReviewItem> item = openItem(listingId, "SAME_GAME");
        if (item.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, listingId + " is not in the review queue");
        }
        matchRepository.saveDecision(listingId, item.get().candidateListingIds().get(0), type);
        return run();
    }

    @Transactional
    public EventMatcher.Result undo(String listingId) {
        matchRepository.deleteDecision(listingId);
        return run();
    }

    /** Confirms or rejects a "probably rescheduled as" link. Either way the two events stay separate. */
    @Transactional
    public EventMatcher.Result decideLink(String postponedListingId, boolean confirmed) {
        EventMatcher.ReviewItem item = openItem(postponedListingId, "RESCHEDULE").orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, postponedListingId + " has no open reschedule question"));
        matchRepository.saveLinkDecision(postponedListingId, item.candidateListingIds().get(0), confirmed);
        return run();
    }

    @Transactional
    public EventMatcher.Result undoLink(String postponedListingId) {
        matchRepository.deleteLinkDecision(postponedListingId);
        return run();
    }

    private Optional<EventMatcher.ReviewItem> openItem(String listingId, String kind) {
        return run().reviewQueue().stream()
                .filter(r -> r.kind().equals(kind) && r.listingId().equals(listingId)).findFirst();
    }
}
