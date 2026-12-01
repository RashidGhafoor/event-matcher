package com.eventmatcher;

import com.eventmatcher.feed.FeedLoader;
import com.eventmatcher.matching.EventMatcher;
import com.eventmatcher.repository.MatchRepository;
import com.eventmatcher.service.MatchService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Starts the app on a throwaway in-memory database (never the file in db/),
 * runs the Flyway migration, and checks storage and review decisions.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:matcher;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "matcher.data-dir=../data"})
class DatabaseTest {

    @Autowired MatchService matchService;
    @Autowired MatchRepository matchRepository;
    @Autowired JdbcTemplate db;

    @BeforeEach
    void clean() {
        db.update("DELETE FROM review_decision");
        db.update("DELETE FROM link_decision");
        db.update("DELETE FROM canonical_event");
        db.update("DELETE FROM listing");
    }

    @Test
    void runningTwiceStoresEachListingOnce() {
        matchService.run();
        matchService.run();
        assertThat(matchRepository.count("listing")).isEqualTo(27);
        assertThat(matchRepository.count("canonical_event")).isEqualTo(16);
        assertThat(matchRepository.count("event_listing")).isEqualTo(27);
        assertThat(matchRepository.count("event_link")).isEqualTo(1);
    }

    @Test
    void uniqueIndexRefusesADuplicatePartnerListing() {
        matchService.run();
        assertThatThrownBy(() -> db.update("""
                INSERT INTO listing (feed, external_id, raw_title, raw_venue, raw_start, status)
                VALUES ('A', 'TS-101', 'dup', 'dup', 'dup', 'SCHEDULED')
                """)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aListingCannotBelongToTwoEvents() {
        matchService.run();
        assertThatThrownBy(() -> db.update("""
                INSERT INTO event_listing (event_id, listing_id)
                SELECT 'E01', id FROM listing WHERE external_id = 'TS-101'
                """)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void mergeDecisionJoinsTheEventAndLeavesTheQueue_andSurvivesTheNextRun() {
        EventMatcher.Result before = matchService.run();
        assertThat(before.reviewQueue()).anyMatch(r -> r.listingId().equals("SM-4409"));

        matchService.decide("SM-4409", EventMatcher.Decision.Type.MERGE);
        EventMatcher.Result after = matchService.run();   // a fresh run reads the decision from the database

        assertThat(after.reviewQueue()).noneMatch(r -> r.listingId().equals("SM-4409"));
        EventMatcher.Event game = after.events().stream()
                .filter(e -> e.listings().stream().anyMatch(l -> l.id().equals("TS-101"))).findFirst().orElseThrow();
        assertThat(game.listings()).extracting(EventMatcher.ListingView::id).contains("SM-4409");
        assertThat(game.decision()).isEqualTo("MERGED_BY_REVIEW");
        assertThat(after.summary().events()).isEqualTo(15);
    }

    @Test
    void keepSeparateLeavesTheQueueButNotItsOwnEvent_andUndoBringsItBack() {
        matchService.decide("TS-701", EventMatcher.Decision.Type.KEEP_SEPARATE);
        EventMatcher.Result kept = matchService.run();
        assertThat(kept.reviewQueue()).noneMatch(r -> r.listingId().equals("TS-701"));
        assertThat(kept.summary().events()).isEqualTo(16);

        EventMatcher.Result undone = matchService.undo("TS-701");
        assertThat(undone.reviewQueue()).anyMatch(r -> r.listingId().equals("TS-701"));
    }

    @Test
    void feedsAreServedAsSentAndListingsGetAReadableLocalTime() {
        var feeds = matchService.feeds();
        assertThat(feeds).extracting(FeedLoader.RawFeed::name).containsExactly("Ticket Source", "Seat Mart", "Gate List");
        assertThat(feeds.get(1).rows()).anyMatch(r -> "2026-12-13 13:00:00".equals(r.get("start_utc")));

        var gl17 = matchService.run().events().stream().flatMap(e -> e.listings().stream())
                .filter(l -> l.id().equals("GL-17")).findFirst().orElseThrow();
        assertThat(gl17.startLocal()).isEqualTo("Sun 13 Dec · 1:00 PM EST");
        assertThat(gl17.feedName()).isEqualTo("Gate List");
    }

    @Test
    void onlyOpenReviewItemsCanBeDecided() {
        assertThatThrownBy(() -> matchService.decide("TS-101", EventMatcher.Decision.Type.MERGE))
                .isInstanceOf(ResponseStatusException.class);
    }
}
