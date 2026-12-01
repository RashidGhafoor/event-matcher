package com.eventmatcher.matching;

import com.eventmatcher.feed.Catalog;
import com.eventmatcher.model.Listing;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Order matters: first the hard "never the same event" rules (a false merge is far
 * worse than a miss), then points for each piece of evidence, then penalties for
 * every guess made while normalising.
 */
public final class PairScorer {

    static final double AUTO_MERGE = 0.90;
    static final double REVIEW = 0.50;

    static final double W_TEAMS = 0.40, W_VENUE = 0.25, W_TIME = 0.25, W_STATUS = 0.10;
    static final double P_TIME_GUESS = 0.15;

    /** Further apart than this, they are different events (doubleheaders are ~6 h apart). */
    static final Duration MAX_GAP = Duration.ofHours(3);
    /** "Same start" for full time points. */
    static final Duration SAME_START = Duration.ofMinutes(15);
    /** How far a makeup game may be from the postponed one to be linked to it. */
    static final Duration RESCHEDULE_WINDOW = Duration.ofDays(14);

    public enum Kind { MATCH, NO_MATCH, RESCHEDULE_LINK }

    public record Score(double value, Kind kind, List<String> reasons) {}

    private PairScorer() {}

    public static Score score(Listing a, Listing b) {
        List<String> why = new ArrayList<>();

        // ---- hard rules: never the same event ----
        if (a.hasTeams() && b.hasTeams() && !a.teams().equals(b.teams())) {
            return no("different teams");
        }
        if (a.venueKey() != null && b.venueKey() != null && !a.venueKey().equals(b.venueKey())) {
            return no("different stadium (" + a.venueName() + ", " + b.venueName() + ")");
        }
        if (a.gameNumber() != null && b.gameNumber() != null && !a.gameNumber().equals(b.gameNumber())) {
            return no("one says Game " + a.gameNumber() + ", the other Game " + b.gameNumber());
        }
        if (a.startUtc() == null || b.startUtc() == null) {
            return no("a start time is missing, so they can't be compared safely");
        }
        Duration gap = Duration.between(a.startUtc(), b.startUtc()).abs();
        boolean sameTeamsAndVenue = a.hasTeams() && a.teams().equals(b.teams()) && Objects.equals(a.venueKey(), b.venueKey());

        // Postponed on one date, played on another: related, but not the same event
        if (sameTeamsAndVenue && a.status() != b.status() && gap.compareTo(MAX_GAP) > 0 && gap.compareTo(RESCHEDULE_WINDOW) <= 0) {
            Listing postponed = a.status() == Listing.Status.POSTPONED ? a : b;
            Listing other = postponed == a ? b : a;
            return new Score(0, Kind.RESCHEDULE_LINK, List.of(
                    postponed.id() + " is postponed and " + other.id() + " has the same teams and venue "
                            + hours(gap) + " later" + (other.makeup() ? " (marked makeup)" : "")
                            + ": probably the rescheduled game, but a human should confirm"));
        }
        if (gap.compareTo(MAX_GAP) > 0) {
            return no("starts " + hours(gap) + " apart, more than the " + MAX_GAP.toHours() + " h limit");
        }

        // ---- evidence ----
        double s = 0;
        if (a.hasTeams() && b.hasTeams()) {
            s += W_TEAMS;
            why.add("same teams");
        } else {
            Listing missing = a.hasTeams() ? b : a;
            why.add(missing.teamAmbiguous()
                    ? missing.id() + " has a team name that could mean several teams, so only venue and time agree"
                    : missing.id() + " names no teams, so only venue and time agree");
        }
        if (a.venueKey() != null && a.venueKey().equals(b.venueKey())) {
            s += W_VENUE;
            why.add(Catalog.norm(a.rawVenue()).equals(Catalog.norm(b.rawVenue()))
                    ? "same venue"
                    : "same venue ('" + a.rawVenue() + "' = '" + b.rawVenue() + "')");
        }
        long minutes = gap.toMinutes();
        if (gap.compareTo(SAME_START) <= 0) {
            s += W_TIME;
            why.add(minutes == 0 ? "same start time" : "start times " + minutes + " min apart");
        } else if (gap.compareTo(Duration.ofHours(1)) <= 0) {
            s += W_TIME * 0.4;
            why.add("start times " + minutes + " min apart");
        } else {
            why.add("start times " + minutes + " min apart (too far for time points)");
        }
        if (a.status() == b.status()) {
            s += W_STATUS;
        } else {
            why.add("status differs: " + a.status().name().toLowerCase() + " vs " + b.status().name().toLowerCase());
        }
        if (a.gameNumber() != null && a.gameNumber().equals(b.gameNumber())) {
            why.add("both say game " + a.gameNumber());
        }

        // ---- penalties for guesses ----
        for (Listing l : List.of(a, b)) {
            if (l.timeGuessed()) {
                s -= P_TIME_GUESS;
                why.add(l.id() + "'s start time was guessed");
            }
        }

        s = Math.round(Math.max(0, Math.min(1, s)) * 100) / 100.0;
        return new Score(s, s >= REVIEW ? Kind.MATCH : Kind.NO_MATCH, List.copyOf(why));
    }

    private static Score no(String reason) {
        return new Score(0, Kind.NO_MATCH, List.of(reason));
    }

    private static String hours(Duration d) {
        long h = d.toHours();
        return h >= 48 ? (h / 24) + " days" : h + " h";
    }
}
