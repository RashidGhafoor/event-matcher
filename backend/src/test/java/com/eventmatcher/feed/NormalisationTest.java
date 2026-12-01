package com.eventmatcher.feed;

import com.eventmatcher.matching.PairScorer;
import com.eventmatcher.model.Listing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;

class NormalisationTest {

    @Test
    void feedB_realUtcIsTrusted() {
        Listing l = FeedLoader.fromB(Map.of("id", "x", "name", "Dolphins vs Chargers", "venue", "Hard Rock Stadium",
                "start_utc", "2026-12-13T18:00:00Z", "status", "scheduled"));
        assertThat(l.startUtc()).isEqualTo(Instant.parse("2026-12-13T18:00:00Z"));
        assertThat(l.timeGuessed()).isFalse();
    }

    @Test
    void feedB_utcColumnWithoutZIsReadAsVenueLocalAndFlagged() {
        Listing l = FeedLoader.fromB(Map.of("id", "x", "name", "Chargers at Dolphins", "venue", "Hard Rock Stadium",
                "start_utc", "2026-12-13 13:00:00", "status", "scheduled"));
        assertThat(l.startUtc()).isEqualTo(Instant.parse("2026-12-13T18:00:00Z"));
        assertThat(l.timeGuessed()).isTrue();
        assertThat(l.flags()).anyMatch(f -> f.contains("has no Z"));
    }

    @Test
    void feedC_shortZoneLabelsUseRealZones() {
        Listing l = FeedLoader.fromC(Map.of("sku", "x", "headline", "SF @ LAR", "place", "Hollywood Park (SoFi)",
                "start", "2026-12-20 4:25pm", "start_tz", "PT", "flags", ""));
        assertThat(l.startUtc()).isEqualTo(Instant.parse("2026-12-21T00:25:00Z"));
        assertThat(l.venueKey()).isEqualTo("sofi");
        assertThat(l.teams()).containsExactlyInAnyOrder("49ers", "rams");
    }

    @Test
    void feedC_daylightSavingIsAppliedFromTheZoneNotAFixedOffset() {
        Listing summer = FeedLoader.fromC(Map.of("sku", "x", "headline", "NYY vs BOS", "place", "Yankee Stadium",
                "start", "2026-07-15 7:05pm", "start_tz", "ET", "flags", ""));
        assertThat(summer.startUtc()).isEqualTo(Instant.parse("2026-07-15T23:05:00Z"));   // EDT, UTC-4
    }

    @Test
    void feedC_blankZoneFallsBackToVenueAndIsFlagged() {
        Listing l = FeedLoader.fromC(Map.of("sku", "x", "headline", "Chargers at Dolphins", "place", "Hard Rock Stadium",
                "start", "2026-12-13 1:00pm", "start_tz", "", "flags", ""));
        assertThat(l.startUtc()).isEqualTo(Instant.parse("2026-12-13T18:00:00Z"));
        assertThat(l.timeGuessed()).isTrue();
    }

    @Test
    void ambiguousMiamiIsNeverGuessed() {
        Listing l = FeedLoader.fromB(Map.of("id", "x", "name", "Miami vs Clemson", "venue", "Hard Rock Stadium",
                "start_utc", "2026-12-12T20:30:00Z", "status", "scheduled"));
        assertThat(l.teams()).isEmpty();
        assertThat(l.teamAmbiguous()).isTrue();
        assertThat(l.flags()).contains("'Miami' could mean Miami Dolphins or Miami Hurricanes, so the teams were not used");
    }

    @Test
    void fullNamesAreNotAmbiguous() {
        Listing l = FeedLoader.fromA(Map.of("listing_id", "x", "title", "Miami Hurricanes vs Clemson Tigers",
                "venue_name", "Hard Rock Stadium", "event_datetime_local", "2026-12-12 15:30",
                "timezone", "America/New_York", "status", "scheduled"));
        assertThat(l.teams()).containsExactlyInAnyOrder("hurricanes", "clemson");
        assertThat(l.teamAmbiguous()).isFalse();
    }

    @Test
    void theRoundIsReadFromTheTitle() {
        assertThat(TitleParser.parse("Conference Finals Game 3").round()).isEqualTo("Conference Finals");
        assertThat(TitleParser.parse("New York Liberty vs Connecticut Sun - Finals Game 3").round()).isEqualTo("Finals");
        assertThat(TitleParser.parse("NYY vs BOS - Game 2").round()).isNull();
        assertThat(TitleParser.parse("NYL vs CON").round()).isNull();
    }

    @Test
    void titlesWithoutTwoSidesHaveNoTeams() {
        assertThat(TitleParser.parse("Holiday Concert: Miami Nights").sides()).isEmpty();
        TitleParser.Parsed finals = TitleParser.parse("Conference Finals Game 3");
        assertThat(finals.sides()).isEmpty();
        assertThat(finals.gameNumber()).isEqualTo(3);
    }

    @Test
    void differentGameNumbersAreNeverTheSameEvent() {
        Listing g1 = FeedLoader.fromC(Map.of("sku", "a", "headline", "NYY vs BOS - Game 1", "place", "Yankee Stadium",
                "start", "2026-12-15 7:05pm", "start_tz", "ET", "flags", ""));
        Listing g2 = FeedLoader.fromC(Map.of("sku", "b", "headline", "NYY vs BOS - Game 2", "place", "Yankee Stadium",
                "start", "2026-12-15 7:05pm", "start_tz", "ET", "flags", ""));
        assertThat(PairScorer.score(g1, g2).kind()).isEqualTo(PairScorer.Kind.NO_MATCH);
    }
}
