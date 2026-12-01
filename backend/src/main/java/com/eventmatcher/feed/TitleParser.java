package com.eventmatcher.feed;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a listing title such as "LAC @ MIA", "NYY vs BOS - Game 2" or
 * "CHI vs NYK (Makeup)" into its two sides, a game number and a makeup marker.
 * A title without a separator ("Holiday Concert: Miami Nights") has no sides.
 */
public final class TitleParser {

    /** @param separator "at" or "vs", as the partner wrote it ("@" counts as "at") */
    /** @param round the words before "Game N", e.g. "Conference Finals"; null when there are none */
    public record Parsed(List<String> sides, String separator, Integer gameNumber, String round, boolean makeup) {}

    private static final Pattern SEPARATOR = Pattern.compile("\\s+(?:at|@|vs\\.?|v\\.?)\\s+", Pattern.CASE_INSENSITIVE);
    private static final Pattern GAME = Pattern.compile("\\bgame\\s+(\\d+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern ROUND = Pattern.compile("([A-Za-z][A-Za-z ]*?)\\s+game\\s+\\d+", Pattern.CASE_INSENSITIVE);
    private static final Pattern MAKEUP = Pattern.compile("\\(\\s*make\\s*-?\\s*up\\s*\\)", Pattern.CASE_INSENSITIVE);

    private TitleParser() {}

    public static Parsed parse(String title) {
        String t = title == null ? "" : title.trim();

        boolean makeup = MAKEUP.matcher(t).find();
        t = MAKEUP.matcher(t).replaceAll("").trim();

        Integer game = null;
        Matcher g = GAME.matcher(t);
        if (g.find()) game = Integer.parseInt(g.group(1));

        // "Yankees vs Red Sox - Finals Game 3": the matchup is the part before " - "
        String matchup = t.contains(" - ") ? t.substring(0, t.indexOf(" - ")) : t;
        String[] parts = SEPARATOR.split(matchup);
        List<String> sides = parts.length == 2 ? List.of(parts[0].trim(), parts[1].trim()) : List.of();
        String separator = null;
        Matcher sep = SEPARATOR.matcher(matchup);
        if (sides.size() == 2 && sep.find()) {
            String s = sep.group().trim().toLowerCase();
            separator = s.equals("at") || s.equals("@") ? "at" : "vs";
        }
        String round = null;
        String label = t.contains(" - ") ? t.substring(t.indexOf(" - ") + 3) : sides.isEmpty() ? t : "";
        Matcher r = ROUND.matcher(label);
        if (r.find()) round = r.group(1).trim();
        return new Parsed(sides, separator, game, round, makeup);
    }
}
