package com.eventmatcher.model;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

/**
 * One listing from one feed, after normalisation. The raw values are kept so a
 * reviewer can always see what the partner actually sent.
 *
 * @param teams       team ids such as "dolphins"; empty when the teams are missing, unknown or ambiguous
 * @param flags       every guess made while normalising, in plain words
 * @param timeGuessed the start time needed a guess (no zone, or "UTC" that wasn't)
 * @param teamTitle   the matchup with our own team names, e.g. "Los Angeles Chargers at Miami Dolphins"; null without teams
 * @param round       the words before "Game N" ("Conference Finals"), or null
 * @param teamAmbiguous a team name could mean several teams, so the teams were not used
 */
public record Listing(
        String id,
        String feed,
        String rawTitle,
        String rawVenue,
        String rawStart,
        Set<String> teams,
        String teamTitle,
        Integer gameNumber,
        String round,
        String venueKey,
        String venueName,
        ZoneId venueZone,
        Instant startUtc,
        Status status,
        boolean makeup,
        List<String> flags,
        boolean timeGuessed,
        boolean teamAmbiguous) {

    public enum Status { SCHEDULED, POSTPONED }

    public boolean hasTeams() {
        return !teams.isEmpty();
    }
}
