package com.eventmatcher.feed;

import com.eventmatcher.model.Listing;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads the three partner feeds (three different schemas) and normalises every
 * row into a {@link Listing}. Each guess is recorded as a flag, never hidden.
 */
public final class FeedLoader {

    static final String FEED_A = "feed_a_ticket_source.csv";
    static final String FEED_B = "feed_b_seat_mart.csv";
    static final String FEED_C = "feed_c_gate_list.csv";

    private static final DateTimeFormatter A_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter B_NAIVE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter C_TIME = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("yyyy-MM-dd h:mma").toFormatter(Locale.US);
    private static final Pattern ISO_UTC = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2})?Z");

    static final List<String[]> FEEDS = List.of(
            new String[] {"A", "Ticket Source", FEED_A},
            new String[] {"B", "Seat Mart", FEED_B},
            new String[] {"C", "Gate List", FEED_C});

    private FeedLoader() {}

    public static String feedName(String letter) {
        return FEEDS.stream().filter(f -> f[0].equals(letter)).map(f -> f[1]).findFirst().orElse(letter);
    }

    public record RawFeed(String feed, String name, String file, List<String> columns, List<Map<String, String>> rows) {}

    public static List<RawFeed> rawFeeds(Path dir) throws IOException {
        List<RawFeed> out = new ArrayList<>();
        for (String[] f : FEEDS) {
            List<Map<String, String>> rows = Csv.read(dir.resolve(f[2]));
            List<String> columns = rows.isEmpty() ? List.of() : List.copyOf(rows.get(0).keySet());
            out.add(new RawFeed(f[0], f[1], f[2], columns, rows));
        }
        return out;
    }

    public static List<Listing> loadAll(Path dir) throws IOException {
        List<Listing> all = new ArrayList<>();
        for (Map<String, String> r : Csv.read(dir.resolve(FEED_A))) all.add(fromA(r));
        for (Map<String, String> r : Csv.read(dir.resolve(FEED_B))) all.add(fromB(r));
        for (Map<String, String> r : Csv.read(dir.resolve(FEED_C))) all.add(fromC(r));
        return all;
    }

    // Feed A: local time plus an IANA zone. The cleanest feed.
    public static Listing fromA(Map<String, String> r) {
        Draft d = new Draft(r.get("listing_id"), "A", r.get("title"), r.get("venue_name"), r.get("event_datetime_local"));
        try {
            ZoneId zone = ZoneId.of(r.get("timezone"));
            d.start = LocalDateTime.parse(d.rawStart, A_TIME).atZone(zone).toInstant();
        } catch (RuntimeException e) {
            d.timeFromVenue("could not read time '" + d.rawStart + "' in zone '" + r.get("timezone") + "'", A_TIME);
        }
        d.status = status(r.get("status"));
        return d.build();
    }

    // Feed B: "start_utc", but the notes warn not every value is really UTC.
    public static Listing fromB(Map<String, String> r) {
        Draft d = new Draft(r.get("id"), "B", r.get("name"), r.get("venue"), r.get("start_utc"));
        if (ISO_UTC.matcher(d.rawStart).matches()) {
            d.start = Instant.parse(d.rawStart.length() == 17 ? d.rawStart.replace("Z", ":00Z") : d.rawStart);
        } else {
            // No "Z": the value looks like a local wall-clock time placed in the UTC column
            d.timeFromVenue("start_utc '" + d.rawStart + "' has no Z, so it was read as the venue's local time", B_NAIVE);
        }
        d.status = status(r.get("status"));
        return d.build();
    }

    // Feed C: loose local time and a short zone label that may be blank.
    public static Listing fromC(Map<String, String> r) {
        Draft d = new Draft(r.get("sku"), "C", r.get("headline"), r.get("place"), r.get("start"));
        String text = d.rawStart.trim().replaceAll("(?i)\\s+([ap]m)$", "$1");   // "1:00 pm" -> "1:00pm"
        Optional<ZoneId> zone = Catalog.zoneForLabel(r.get("start_tz"));
        if (zone.isPresent()) {
            try {
                d.start = LocalDateTime.parse(text, C_TIME).atZone(zone.get()).toInstant();
            } catch (DateTimeParseException e) {
                d.flags.add("could not read time '" + d.rawStart + "'");
                d.timeGuessed = true;
            }
        } else {
            String label = r.get("start_tz");
            d.timeFromVenue(label == null || label.isBlank()
                    ? "no time zone given, so the venue's zone was used"
                    : "unknown time zone '" + label + "', so the venue's zone was used", C_TIME, text);
        }
        String flags = r.getOrDefault("flags", "").toLowerCase();
        d.status = flags.contains("postponed") ? Listing.Status.POSTPONED : Listing.Status.SCHEDULED;
        d.makeup = flags.contains("makeup");
        return d.build();
    }

    private static Listing.Status status(String s) {
        return "postponed".equalsIgnoreCase(s == null ? "" : s.trim()) ? Listing.Status.POSTPONED : Listing.Status.SCHEDULED;
    }

    private static final class Draft {
        final String id, feed, rawTitle, rawVenue, rawStart;
        final List<String> flags = new ArrayList<>();
        final Optional<Catalog.Venue> venue;
        Instant start;
        Listing.Status status = Listing.Status.SCHEDULED;
        boolean makeup, timeGuessed;

        Draft(String id, String feed, String title, String venue, String start) {
            this.id = id;
            this.feed = feed;
            this.rawTitle = title == null ? "" : title.trim();
            this.rawVenue = venue == null ? "" : venue.trim();
            this.rawStart = start == null ? "" : start.trim();
            this.venue = Catalog.venue(this.rawVenue);
            if (this.venue.isEmpty()) flags.add("venue '" + this.rawVenue + "' is not in the venue list");
        }

        void timeFromVenue(String why, DateTimeFormatter fmt) {
            timeFromVenue(why, fmt, rawStart);
        }

        /** Reads the time as the venue's local time. Always a guess, so it is flagged. */
        void timeFromVenue(String why, DateTimeFormatter fmt, String text) {
            timeGuessed = true;
            if (venue.isEmpty()) {
                flags.add(why + " (but the venue is unknown, so no time could be worked out)");
                return;
            }
            try {
                start = LocalDateTime.parse(text, fmt).atZone(venue.get().zone()).toInstant();
                flags.add(why);
            } catch (DateTimeParseException e) {
                flags.add("could not read time '" + rawStart + "'");
            }
        }

        Listing build() {
            TitleParser.Parsed p = TitleParser.parse(rawTitle);
            makeup = makeup || p.makeup();
            Set<String> teams = new LinkedHashSet<>();
            String teamTitle = null;
            boolean teamAmbiguous = false;
            if (p.sides().size() == 2) {
                List<Catalog.Team> left = Catalog.teamCandidates(p.sides().get(0));
                List<Catalog.Team> right = Catalog.teamCandidates(p.sides().get(1));
                Catalog.Team l = resolve(p.sides().get(0), left);
                Catalog.Team r = resolve(p.sides().get(1), right);
                if (l != null && r != null) {
                    teams.add(l.key());
                    teams.add(r.key());
                    teamTitle = l.name() + " " + p.separator() + " " + r.name();
                }
                teamAmbiguous = left.size() > 1 || right.size() > 1;
            } else {
                flags.add("title names no teams");
            }
            return new Listing(id, feed, rawTitle, rawVenue, rawStart, Set.copyOf(teams), teamTitle, p.gameNumber(), p.round(),
                    venue.map(Catalog.Venue::key).orElse(null), venue.map(Catalog.Venue::name).orElse(rawVenue),
                    venue.map(Catalog.Venue::zone).orElse(null), start, status, makeup, List.copyOf(flags),
                    timeGuessed, teamAmbiguous);
        }

        /** A name that could mean several teams is never settled by a guess: a person decides. */
        private Catalog.Team resolve(String name, List<Catalog.Team> candidates) {
            if (candidates.isEmpty()) {
                flags.add("team '" + name + "' is not in the team list");
                return null;
            }
            if (candidates.size() > 1) {
                flags.add("'" + name + "' could mean " + candidates.stream().map(Catalog.Team::name)
                        .collect(Collectors.joining(" or ")) + ", so the teams were not used");
                return null;
            }
            return candidates.get(0);
        }
    }
}
