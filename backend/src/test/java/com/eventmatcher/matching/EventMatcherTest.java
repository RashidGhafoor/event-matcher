package com.eventmatcher.matching;

import com.eventmatcher.feed.FeedLoader;
import com.eventmatcher.model.Listing;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Runs against the real feeds in data/, one test per trap. */
class EventMatcherTest {

    static EventMatcher.Result result;

    @BeforeAll
    static void run() throws Exception {
        result = EventMatcher.match(FeedLoader.loadAll(Path.of("../data")));
    }

    @Test
    void everyListingEndsUpInExactlyOneEvent() {
        List<String> ids = result.events().stream().flatMap(e -> e.listings().stream()).map(EventMatcher.ListingView::id).toList();
        assertThat(ids).hasSize(27).doesNotHaveDuplicates();
    }

    @Test
    void chargersAtDolphins_cleanListingsMerge_guessedTimesGoToReview() {
        EventMatcher.Event game = eventOf("TS-101");
        assertThat(ids(game)).containsExactlyInAnyOrder("TS-101", "SM-4401", "GL-17");
        assertThat(game.decision()).isEqualTo("AUTO_MERGED");

        // "UTC" column without a Z, and a blank time zone: right event, but not merged automatically
        for (String guessed : List.of("SM-4409", "GL-99")) {
            assertThat(eventOf(guessed).decision()).isEqualTo("SINGLE");
            EventMatcher.ReviewItem item = review(guessed).orElseThrow();
            assertThat(item.candidateEventId()).isEqualTo(game.id());
            assertThat(item.score()).isLessThan(PairScorer.AUTO_MERGE);
            assertThat(item.reasons()).anyMatch(r -> r.contains("duplicate listing"));
        }
    }

    @Test
    void collegeMiamiIsNeverMergedWithTheDolphins() {
        assertThat(ids(eventOf("TS-101"))).doesNotContain("TS-102", "SM-4402");

        // "Miami vs Clemson": "Miami" could be either team, so a person decides
        assertThat(ids(eventOf("TS-102"))).containsExactly("TS-102");
        EventMatcher.ReviewItem item = review("SM-4402").orElseThrow();
        assertThat(item.candidateEventId()).isEqualTo(eventOf("TS-102").id());
        assertThat(item.score()).isEqualTo(0.60);
        assertThat(item.reasons()).anyMatch(r -> r.contains("could mean several teams"));
    }

    @Test
    void doubleheaderStaysTwoGames() {
        assertThat(ids(eventOf("TS-201"))).containsExactlyInAnyOrder("TS-201", "SM-5501");
        assertThat(ids(eventOf("TS-202"))).containsExactlyInAnyOrder("TS-202", "GL-22");
    }

    @Test
    void fenwayMatchesAcrossTheUtcDateChange_andStaysApartFromYankeeStadium() {
        assertThat(ids(eventOf("TS-203"))).containsExactlyInAnyOrder("TS-203", "SM-5502");
    }

    @Test
    void postponedAndMakeupAreLinkedNotMerged() {
        EventMatcher.Event postponed = eventOf("TS-301");
        EventMatcher.Event makeup = eventOf("GL-30");
        assertThat(ids(postponed)).containsExactlyInAnyOrder("TS-301", "SM-6601");
        assertThat(ids(makeup)).containsExactlyInAnyOrder("SM-6602", "GL-30");
        assertThat(postponed.id()).isNotEqualTo(makeup.id());
        assertThat(result.links()).anyMatch(l -> l.fromEventId().equals(postponed.id())
                && l.toEventId().equals(makeup.id()) && l.type().equals("PROBABLY_RESCHEDULED_AS"));
    }

    @Test
    void listingWithoutTeamNamesGoesToReviewNeverAutoMerge() {
        EventMatcher.Event finals = eventOf("SM-9901");
        assertThat(ids(finals)).containsExactlyInAnyOrder("SM-9901", "GL-70");
        assertThat(eventOf("TS-701").decision()).isEqualTo("SINGLE");
        assertThat(review("TS-701")).hasValueSatisfying(r -> assertThat(r.candidateEventId()).isEqualTo(finals.id()));
    }

    @Test
    void sameVenueSameDayConcertAndOneFeedOnlyGameStayOnTheirOwn() {
        for (String id : List.of("TS-601", "GL-55")) {
            assertThat(ids(eventOf(id))).containsExactly(id);
            assertThat(review(id)).isEmpty();
        }
    }

    @Test
    void venueAliasesAreRecognised() {
        assertThat(ids(eventOf("TS-401"))).containsExactlyInAnyOrder("TS-401", "SM-7701", "GL-41");
    }

    @Test
    void everyPairInsideAnAutoMergedEventPassesTheAutoMergeBar() throws Exception {
        Map<String, Listing> byId = FeedLoader.loadAll(Path.of("../data")).stream()
                .collect(Collectors.toMap(Listing::id, l -> l));
        for (EventMatcher.Event e : result.events()) {
            if (!e.decision().equals("AUTO_MERGED")) continue;
            List<String> ids = ids(e);
            for (int i = 0; i < ids.size(); i++) {
                for (int j = i + 1; j < ids.size(); j++) {
                    PairScorer.Score s = PairScorer.score(byId.get(ids.get(i)), byId.get(ids.get(j)));
                    assertThat(s.value()).as(ids.get(i) + " / " + ids.get(j)).isGreaterThanOrEqualTo(PairScorer.AUTO_MERGE);
                }
            }
        }
    }

    @Test
    void aCleanDuplicateFromTheSameFeedGoesToReview_notMergedQuietly() throws Exception {
        List<Listing> listings = new java.util.ArrayList<>(FeedLoader.loadAll(Path.of("../data")));
        listings.add(FeedLoader.fromB(Map.of("id", "SM-4401-DUP", "name", "Dolphins vs Chargers", "venue", "Hard Rock Stadium",
                "start_utc", "2026-12-13T18:00:00Z", "status", "scheduled")));
        EventMatcher.Result r = EventMatcher.match(listings);

        EventMatcher.Event game = r.events().stream().filter(e -> ids(e).contains("TS-101")).findFirst().orElseThrow();
        assertThat(ids(game)).containsExactlyInAnyOrder("TS-101", "SM-4401", "GL-17");

        EventMatcher.ReviewItem item = r.reviewQueue().stream()
                .filter(i -> i.listingId().equals("SM-4401-DUP")).findFirst().orElseThrow();
        assertThat(item.score()).isEqualTo(1.0);
        assertThat(item.candidateEventId()).isEqualTo(game.id());
        assertThat(item.reasons()).anyMatch(s -> s.contains("feed B already lists this event as SM-4401"));
    }

    @Test
    void reviewItemsShowWhatWouldBeSaved_titleFromAListingThatNamesTheTeams() {
        // TS-701 has no team names, so a merge keeps the Liberty vs Sun title
        EventMatcher.Preview p = review("TS-701").orElseThrow().ifMerged();
        assertThat(p.title()).isEqualTo("New York Liberty vs Connecticut Sun - Game 3");
        assertThat(p.venue()).isEqualTo("Madison Square Garden");
        assertThat(p.startLocal()).isEqualTo("Tue 22 Dec 2026, 7:30 PM EST");
        assertThat(p.listings()).isEqualTo(3);

        // GL-99's time was guessed, so the event keeps the feed A title and time
        EventMatcher.Preview chargers = review("GL-99").orElseThrow().ifMerged();
        assertThat(chargers.title()).isEqualTo("Los Angeles Chargers at Miami Dolphins");
        assertThat(chargers.listings()).isEqualTo(4);
    }

    @Test
    void eventTitlesUseOurOwnTeamNames() {
        assertThat(eventOf("SM-6602").title()).isEqualTo("Chicago Bulls vs New York Knicks");   // feed B wrote "Bulls vs Knicks"
        assertThat(eventOf("GL-22").title()).isEqualTo("New York Yankees vs Boston Red Sox - Game 2");
        assertThat(eventOf("TS-601").title()).isEqualTo("Holiday Concert: Miami Nights");     // no teams: kept as sent
    }

    @Test
    void theMakeupLinkIsAQuestionForAPerson() throws Exception {
        EventMatcher.ReviewItem item = result.reviewQueue().stream()
                .filter(r -> r.kind().equals("RESCHEDULE")).findFirst().orElseThrow();
        assertThat(item.listingId()).isEqualTo("TS-301");
        assertThat(item.candidateEventId()).isEqualTo(eventOf("SM-6602").id());
        assertThat(item.score()).isNull();
        assertThat(item.ifMerged()).isNull();

        List<Listing> listings = FeedLoader.loadAll(Path.of("../data"));
        EventMatcher.Result confirmed = EventMatcher.match(listings, Map.of(),
                List.of(new EventMatcher.LinkDecision("TS-301", "SM-6602", true)));
        assertThat(confirmed.links()).singleElement().satisfies(l -> assertThat(l.confirmed()).isTrue());
        assertThat(confirmed.reviewQueue()).noneMatch(r -> r.kind().equals("RESCHEDULE"));
        assertThat(confirmed.events()).hasSize(16);   // a confirmed link still never merges

        EventMatcher.Result rejected = EventMatcher.match(listings, Map.of(),
                List.of(new EventMatcher.LinkDecision("SM-6601", "GL-30", false)));   // any listing of each event counts
        assertThat(rejected.links()).isEmpty();
        assertThat(rejected.reviewQueue()).noneMatch(r -> r.kind().equals("RESCHEDULE"));
    }

    @Test
    void similarEventsSayWhyTheyWereNotMerged() {
        EventMatcher.Event game1 = eventOf("TS-201"), game2 = eventOf("TS-202"), fenway = eventOf("TS-203");
        assertThat(game1.notMerged()).contains(
                new EventMatcher.NotMerged(game2.id(), "starts 6 h apart, more than the 3 h limit"),
                new EventMatcher.NotMerged(fenway.id(), "different stadium (Yankee Stadium, Fenway Park)"));
        assertThat(eventOf("TS-102").notMerged()).contains(new EventMatcher.NotMerged(eventOf("TS-101").id(), "different teams"));
        // The postponed game is explained by its link, not here
        assertThat(eventOf("TS-301").notMerged()).isEmpty();
    }

    @Test
    void differentRoundNamesAreAWarning() {
        // "Conference Finals Game 3" vs "Finals Game 3": same game number, maybe not the same round
        assertThat(review("TS-701").orElseThrow().reasons())
                .contains("TS-701 says 'Conference Finals', SM-9901 says 'Finals'");
    }

    static EventMatcher.Event eventOf(String listingId) {
        return result.events().stream().filter(e -> ids(e).contains(listingId)).findFirst().orElseThrow();
    }

    static List<String> ids(EventMatcher.Event e) {
        return e.listings().stream().map(EventMatcher.ListingView::id).toList();
    }

    static Optional<EventMatcher.ReviewItem> review(String listingId) {
        return result.reviewQueue().stream().filter(r -> r.listingId().equals(listingId)).findFirst();
    }
}
