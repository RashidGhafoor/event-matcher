package com.eventmatcher.feed;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Hand-made reference data: team names and venue aliases seen in the sample feeds.
 * In a real system this would be a table that ops can edit, not code.
 */
public final class Catalog {

    public record Team(String key, String name) {}

    public record Venue(String key, String name, ZoneId zone) {}

    private static final Map<String, List<Team>> TEAMS = new HashMap<>();
    private static final Map<String, Venue> VENUES = new HashMap<>();
    private static final Map<String, ZoneId> ZONE_LABELS = new HashMap<>();

    static {
        team("chargers", "Los Angeles Chargers", "los angeles chargers", "la chargers", "chargers", "lac");
        team("dolphins", "Miami Dolphins", "miami dolphins", "dolphins", "miami", "mia");
        team("49ers", "San Francisco 49ers", "san francisco 49ers", "49ers", "sf");
        team("rams", "Los Angeles Rams", "los angeles rams", "la rams", "rams", "lar");
        team("hurricanes", "Miami Hurricanes", "miami hurricanes", "hurricanes", "miami");
        team("clemson", "Clemson Tigers", "clemson tigers", "clemson");
        team("yankees", "New York Yankees", "new york yankees", "yankees", "nyy");
        team("red-sox", "Boston Red Sox", "boston red sox", "red sox", "bos");
        team("bulls", "Chicago Bulls", "chicago bulls", "bulls", "chi");
        team("knicks", "New York Knicks", "new york knicks", "knicks", "nyk");
        team("nuggets", "Denver Nuggets", "denver nuggets", "nuggets", "den");
        team("suns", "Phoenix Suns", "phoenix suns", "suns", "phx");
        team("liberty", "New York Liberty", "new york liberty", "liberty", "nyl");
        team("connecticut-sun", "Connecticut Sun", "connecticut sun", "sun", "con");
        team("melbourne", "Melbourne", "melbourne");
        team("sydney", "Sydney", "sydney");

        venue("hard-rock", "Hard Rock Stadium", "America/New_York", "hard rock stadium", "hard rock stad");
        venue("yankee-stadium", "Yankee Stadium", "America/New_York", "yankee stadium");
        venue("fenway", "Fenway Park", "America/New_York", "fenway park");
        venue("united-center", "United Center", "America/Chicago", "united center");
        venue("sofi", "SoFi Stadium", "America/Los_Angeles", "sofi stadium", "sofi", "hollywood park sofi");
        venue("ball-arena", "Ball Arena", "America/Denver", "ball arena");
        venue("msg", "Madison Square Garden", "America/New_York", "madison square garden", "the garden", "msg");
        venue("mcg", "Melbourne Cricket Ground", "Australia/Melbourne", "mcg", "melbourne cricket ground");

        // Short labels map to real zones, so daylight saving is applied correctly
        for (String l : List.of("et", "est", "edt")) ZONE_LABELS.put(l, ZoneId.of("America/New_York"));
        for (String l : List.of("ct", "cst", "cdt")) ZONE_LABELS.put(l, ZoneId.of("America/Chicago"));
        for (String l : List.of("mt", "mst", "mdt")) ZONE_LABELS.put(l, ZoneId.of("America/Denver"));
        for (String l : List.of("pt", "pst", "pdt")) ZONE_LABELS.put(l, ZoneId.of("America/Los_Angeles"));
        for (String l : List.of("aedt", "aest")) ZONE_LABELS.put(l, ZoneId.of("Australia/Sydney"));
    }

    private Catalog() {}

    private static void team(String key, String name, String... aliases) {
        Team t = new Team(key, name);
        for (String a : aliases) TEAMS.computeIfAbsent(a, k -> new ArrayList<>()).add(t);
    }

    private static void venue(String key, String name, String zone, String... aliases) {
        Venue v = new Venue(key, name, ZoneId.of(zone));
        for (String a : aliases) VENUES.put(a, v);
    }

    /** Every team a name could mean. More than one means the name is ambiguous ("Miami"). */
    public static List<Team> teamCandidates(String raw) {
        return TEAMS.getOrDefault(norm(raw), List.of());
    }

    /** Tries the whole name, then the part before a comma ("Yankee Stadium, Bronx"). */
    public static Optional<Venue> venue(String raw) {
        if (raw == null) return Optional.empty();
        Venue v = VENUES.get(norm(raw));
        if (v == null && raw.contains(",")) v = VENUES.get(norm(raw.substring(0, raw.indexOf(','))));
        return Optional.ofNullable(v);
    }

    public static Optional<ZoneId> zoneForLabel(String label) {
        if (label == null || label.isBlank()) return Optional.empty();
        return Optional.ofNullable(ZONE_LABELS.get(label.trim().toLowerCase()));
    }

    /** Lower case, punctuation to spaces, single spaces. */
    public static String norm(String s) {
        return s == null ? "" : s.toLowerCase().replaceAll("[^a-z0-9]+", " ").trim();
    }
}
