package com.eventmatcher.matching;

import com.eventmatcher.feed.Catalog;
import com.eventmatcher.feed.FeedLoader;
import com.eventmatcher.model.Listing;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Groups listings into canonical events.
 *
 * 1. Score every pair of listings.
 * 2. Join pairs scoring at or above the auto-merge bar into groups.
 * 3. Check every pair inside a group: if any two members are ruled "never the
 *    same event", the group is split and sent to review. This stops a chain of
 *    strong links from quietly joining two different games.
 * 4. Pairs between the review bar and the auto-merge bar become review items.
 *    Those listings stay as their own events until a human merges them.
 * 5. Postponed listings get a "probably rescheduled as" link, never a merge.
 * 6. Human review decisions are applied on top: MERGE joins the listing to the
 *    event it was compared with; KEEP_SEPARATE removes it from the queue.
 *
 * Every listing ends up in exactly one event, so nothing is dropped.
 */
public final class EventMatcher {

    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("EEE d MMM yyyy, h:mm a z");
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("EEE d MMM · h:mm a z", java.util.Locale.US);


    public record Result(Summary summary, List<Event> events, List<ReviewItem> reviewQueue, List<Link> links,
                  List<Decision> decisions) {}

    public record Summary(int listings, int events, int autoMerged, int mergedByReview, int singles, int reviewItems,
                   int links, int decisions, double autoMergeThreshold, double reviewThreshold) {}

    /**
     * @param notMerged similar events this one was kept apart from (same teams, or same stadium within a day), and why
     */
    public record Event(String id, String decision, Double confidence, String title, String venue, Instant startUtc,
                 String startLocal, String status, List<ListingView> listings, List<String> notes,
                 List<NotMerged> notMerged) {}

    /** "Not merged with E11: starts 6 h apart, more than the 3 h limit". */
    public record NotMerged(String eventId, String reason) {}

    /**
     * @param start      the value exactly as the partner sent it
     * @param startUtc   the normalised start time (null if it could not be worked out)
     * @param startLocal the normalised start in the venue's time zone, for people to read
     */
    public record ListingView(String id, String feed, String feedName, String title, String venue, String start,
                       Instant startUtc, String startLocal, List<String> flags) {}

    /**
     * @param kind     SAME_GAME (merge or keep separate) or RESCHEDULE (is this the makeup of a postponed game?)
     * @param score    null for RESCHEDULE: it is a yes/no about a link, not a match score
     * @param ifMerged null for RESCHEDULE: a link never merges
     */
    public record ReviewItem(String kind, String listingId, String candidateEventId, List<String> candidateListingIds,
                      Double score, List<String> reasons, String question, Preview ifMerged) {}

    /** The event that would be saved if a reviewer answers "yes", built by the same rules as a real merge. */
    public record Preview(String title, String venue, String startLocal, int listings) {}

    /** A human's answer to a review item, keyed by listing ids (event ids change between runs). */
    public record Decision(String listingId, String targetListingId, Type type) {
        public enum Type { MERGE, KEEP_SEPARATE }
    }

    public record Link(String fromEventId, String toEventId, String type, boolean confirmed, List<String> reasons) {}

    /** A person's answer about a postponed listing and its probable makeup listing. */
    public record LinkDecision(String postponedListingId, String makeupListingId, boolean confirmed) {}

    private EventMatcher() {}

    public static Result match(List<Listing> listings) {
        return match(listings, Map.of(), List.of());
    }

    public static Result match(List<Listing> listings, Map<String, Decision> decisions, List<LinkDecision> linkDecisions) {
        int n = listings.size();
        PairScorer.Score[][] scores = new PairScorer.Score[n][n];
        UnionFind uf = new UnionFind(n);
        List<int[]> strong = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                PairScorer.Score s = PairScorer.score(listings.get(i), listings.get(j));
                scores[i][j] = scores[j][i] = s;
                if (s.kind() == PairScorer.Kind.MATCH && s.value() >= PairScorer.AUTO_MERGE) strong.add(new int[] {i, j});
            }
        }
        // Strongest first. A partner listing the same event twice is never merged quietly: if both
        // sides already hold a listing from the same feed, the pair goes to review instead.
        strong.sort(Comparator.comparingDouble((int[] p) -> -scores[p[0]][p[1]].value()));
        Map<Integer, Set<String>> feedsOf = new HashMap<>();
        for (int i = 0; i < n; i++) feedsOf.put(i, new HashSet<>(Set.of(listings.get(i).feed())));
        for (int[] p : strong) {
            int ra = uf.find(p[0]), rb = uf.find(p[1]);
            if (ra == rb || !Collections.disjoint(feedsOf.get(ra), feedsOf.get(rb))) continue;
            uf.union(ra, rb);
            Set<String> merged = new HashSet<>(feedsOf.get(ra));
            merged.addAll(feedsOf.get(rb));
            feedsOf.put(uf.find(ra), merged);
        }

        // Human merges, on top of the automatic ones
        Set<String> humanMerged = new HashSet<>();
        for (Decision d : decisions.values()) {
            if (d.type() != Decision.Type.MERGE) continue;
            int a = indexOfOrMinus(listings, d.listingId()), b = indexOfOrMinus(listings, d.targetListingId());
            if (a < 0 || b < 0) continue;
            uf.union(a, b);
            humanMerged.add(d.listingId());
        }

        // Groups, then the consistency check inside each group
        Map<Integer, List<Integer>> byRoot = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) byRoot.computeIfAbsent(uf.find(i), k -> new ArrayList<>()).add(i);
        List<List<Integer>> groups = new ArrayList<>();
        List<String> conflictNotes = new ArrayList<>();
        for (List<Integer> g : byRoot.values()) {
            String conflict = conflictIn(g, scores, listings);
            if (conflict == null) {
                groups.add(g);
            } else {
                conflictNotes.add(conflict);
                for (int i : g) groups.add(List.of(i));
            }
        }

        // Stable order: by start time, then feed id
        groups.sort(Comparator.comparing((List<Integer> g) -> start(g, listings), Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(g -> listings.get(g.get(0)).id()));
        int[] groupOf = new int[n];
        List<String> ids = new ArrayList<>();
        for (int gi = 0; gi < groups.size(); gi++) {
            for (int i : groups.get(gi)) groupOf[i] = gi;
            ids.add(String.format("E%02d", gi + 1));
        }

        // Review items: each listing in a single-listing event keeps only its best candidate
        Map<Integer, ReviewItem> bestForSingle = new HashMap<>();
        Map<String, Link> links = new LinkedHashMap<>();
        List<ReviewItem> linkReview = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                int gi = groupOf[i], gj = groupOf[j];
                if (gi == gj) continue;
                PairScorer.Score s = scores[i][j];
                if (s.kind() == PairScorer.Kind.RESCHEDULE_LINK) {
                    Listing li = listings.get(i);
                    int from = li.status() == Listing.Status.POSTPONED ? gi : gj;
                    int to = from == gi ? gj : gi;
                    if (links.containsKey(from + ">" + to)) continue;
                    Optional<LinkDecision> answer = answerFor(linkDecisions, groups.get(from), groups.get(to), listings);
                    if (answer.isPresent() && !answer.get().confirmed()) {
                        links.put(from + ">" + to, null);   // rejected by a person: no link
                        continue;
                    }
                    boolean confirmed = answer.isPresent();
                    List<String> reasons = new ArrayList<>(s.reasons());
                    if (confirmed) reasons.add("confirmed by a reviewer");
                    links.put(from + ">" + to, new Link(ids.get(from), ids.get(to), "PROBABLY_RESCHEDULED_AS", confirmed,
                            List.copyOf(reasons)));
                    if (!confirmed) {
                        Listing postponed = listings.get(groups.get(from).get(0));
                        List<String> makeupIds = groups.get(to).stream().map(x -> listings.get(x).id()).toList();
                        linkReview.add(new ReviewItem("RESCHEDULE", postponed.id(), ids.get(to), makeupIds, null, s.reasons(),
                                "Is " + ids.get(to) + " the makeup of the postponed game " + ids.get(from) + "?", null));
                    }
                } else if (s.kind() == PairScorer.Kind.MATCH) {
                    for (int[] side : new int[][] {{i, gj}, {j, gi}}) {
                        int listing = side[0], candidate = side[1];
                        if (groups.get(groupOf[listing]).size() != 1) continue;
                        if (decisions.containsKey(listings.get(listing).id())) continue;   // already answered
                        ReviewItem cur = bestForSingle.get(listing);
                        if (cur == null || s.value() > cur.score()) {
                            bestForSingle.put(listing, reviewItem(listings.get(listing), ids.get(candidate),
                                    groups.get(candidate), s, listings));
                        }
                    }
                }
            }
        }
        // Two singles pointing at each other: keep one item, not both directions
        List<ReviewItem> review = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        bestForSingle.values().stream().sorted(Comparator.comparing(ReviewItem::score).reversed()
                .thenComparing(ReviewItem::listingId)).forEach(r -> {
            String self = ids.get(groupOf[indexOf(listings, r.listingId())]);
            String key = self.compareTo(r.candidateEventId()) < 0 ? self + r.candidateEventId() : r.candidateEventId() + self;
            if (seen.add(key)) review.add(r);
        });
        review.addAll(linkReview);   // after the scored questions

        // Why similar events were kept apart. Pairs that already have a question or a link are explained there.
        Set<String> explained = new HashSet<>();
        for (ReviewItem r : review) {
            String self = ids.get(groupOf[indexOf(listings, r.listingId())]);
            explained.add(self + ">" + r.candidateEventId());
            explained.add(r.candidateEventId() + ">" + self);
        }
        for (String key : links.keySet()) {
            String[] fromTo = key.split(">");
            explained.add(ids.get(Integer.parseInt(fromTo[0])) + ">" + ids.get(Integer.parseInt(fromTo[1])));
            explained.add(ids.get(Integer.parseInt(fromTo[1])) + ">" + ids.get(Integer.parseInt(fromTo[0])));
        }
        List<Map<String, String>> notMerged = new ArrayList<>();
        for (int gi = 0; gi < groups.size(); gi++) notMerged.add(new LinkedHashMap<>());
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int gi = groupOf[i], gj = groupOf[j];
                if (gi == gj || !looksAlike(listings.get(i), listings.get(j))) continue;
                if (scores[i][j].kind() != PairScorer.Kind.NO_MATCH) continue;
                if (explained.contains(ids.get(gi) + ">" + ids.get(gj))) continue;
                notMerged.get(gi).putIfAbsent(ids.get(gj), scores[i][j].reasons().get(0));
            }
        }

        List<Event> events = new ArrayList<>();
        for (int gi = 0; gi < groups.size(); gi++) {
            List<NotMerged> why = notMerged.get(gi).entrySet().stream().map(e -> new NotMerged(e.getKey(), e.getValue())).toList();
            events.add(event(ids.get(gi), groups.get(gi), scores, listings, review, conflictNotes, humanMerged, decisions, why));
        }
        int auto = count(events, "AUTO_MERGED"), human = count(events, "MERGED_BY_REVIEW"), single = count(events, "SINGLE");
        List<Link> kept = links.values().stream().filter(Objects::nonNull).toList();
        Summary summary = new Summary(n, events.size(), auto, human, single, review.size(), kept.size(), decisions.size(),
                PairScorer.AUTO_MERGE, PairScorer.REVIEW);
        List<Decision> applied = decisions.values().stream().sorted(Comparator.comparing(Decision::listingId)).toList();
        return new Result(summary, events, review, kept, applied);
    }

    /** An answer counts for a link if it names any listing of the postponed event and any listing of the makeup event. */
    private static Optional<LinkDecision> answerFor(List<LinkDecision> answers, List<Integer> from, List<Integer> to,
                                                    List<Listing> listings) {
        Set<String> fromIds = new HashSet<>(), toIds = new HashSet<>();
        from.forEach(x -> fromIds.add(listings.get(x).id()));
        to.forEach(x -> toIds.add(listings.get(x).id()));
        return answers.stream()
                .filter(a -> fromIds.contains(a.postponedListingId()) && toIds.contains(a.makeupListingId()))
                .findFirst();
    }

    private static String conflictIn(List<Integer> g, PairScorer.Score[][] scores, List<Listing> listings) {
        for (int a = 0; a < g.size(); a++) {
            for (int b = a + 1; b < g.size(); b++) {
                PairScorer.Score s = scores[g.get(a)][g.get(b)];
                if (s.kind() != PairScorer.Kind.MATCH) {
                    return listings.get(g.get(a)).id() + " and " + listings.get(g.get(b)).id()
                            + " were linked through other listings but conflict (" + String.join("; ", s.reasons())
                            + "), so the group was split for review";
                }
            }
        }
        return null;
    }

    private static ReviewItem reviewItem(Listing l, String candidateId, List<Integer> candidate, PairScorer.Score s,
                                         List<Listing> listings) {
        List<String> reasons = new ArrayList<>(s.reasons());
        for (int c : candidate) {
            if (listings.get(c).feed().equals(l.feed())) {
                reasons.add("feed " + l.feed() + " already lists this event as " + listings.get(c).id()
                        + ": probably a duplicate listing from the partner");
                break;
            }
        }
        // "Conference Finals Game 3" vs "Finals Game 3": the same game number, but maybe not the same round
        if (l.round() != null) {
            for (int c : candidate) {
                Listing o = listings.get(c);
                if (o.round() != null && !Catalog.norm(o.round()).equals(Catalog.norm(l.round()))) {
                    reasons.add(l.id() + " says '" + l.round() + "', " + o.id() + " says '" + o.round() + "'");
                    break;
                }
            }
        }
        String question = "Is " + l.id() + " (" + l.rawTitle() + ") the same event as " + candidateId + "?";
        List<String> candidateIds = candidate.stream().map(c -> listings.get(c).id()).toList();
        List<Listing> merged = new ArrayList<>(candidate.stream().map(listings::get).toList());
        merged.add(l);
        Listing best = best(merged);
        Preview ifMerged = new Preview(title(merged, best), best.venueName(), localStart(best), merged.size());
        return new ReviewItem("SAME_GAME", l.id(), candidateId, candidateIds, s.value(), List.copyOf(reasons), question, ifMerged);
    }

    /** The listing an event takes its title and time from: one that names the teams, then no guessed time, then feed A. */
    private static Listing best(List<Listing> members) {
        return members.stream()
                .sorted(Comparator.comparing((Listing l) -> !l.hasTeams()).thenComparing(Listing::timeGuessed)
                        .thenComparing(Listing::feed))
                .findFirst().orElseThrow();
    }

    /**
     * The event's title uses our own names from the catalog, not one partner's spelling. A game number
     * from any listing is kept ("Game 2"). Without known teams, the best listing's own title is used.
     */
    private static String title(List<Listing> members, Listing best) {
        if (best.teamTitle() == null) return best.rawTitle();
        return best.teamTitle() + members.stream().map(Listing::gameNumber).filter(Objects::nonNull).findFirst()
                .map(n -> " - Game " + n).orElse("");
    }

    private static String localStart(Listing l) {
        return l.startUtc() == null || l.venueZone() == null ? null : LOCAL.format(l.startUtc().atZone(l.venueZone()));
    }

    /** Worth explaining: the same teams (any day, any stadium), or the same stadium within a day. */
    private static boolean looksAlike(Listing a, Listing b) {
        if (a.hasTeams() && a.teams().equals(b.teams())) return true;
        return a.venueKey() != null && a.venueKey().equals(b.venueKey()) && a.startUtc() != null && b.startUtc() != null
                && java.time.Duration.between(a.startUtc(), b.startUtc()).abs().toHours() < 24;
    }

    private static Event event(String id, List<Integer> g, PairScorer.Score[][] scores, List<Listing> listings,
                               List<ReviewItem> review, List<String> conflictNotes, Set<String> humanMerged,
                               Map<String, Decision> decisions, List<NotMerged> notMerged) {
        List<Listing> members = g.stream().map(listings::get).toList();
        Listing best = best(members);
        Double confidence = null;
        if (g.size() > 1) {
            double min = 1;
            for (int a = 0; a < g.size(); a++)
                for (int b = a + 1; b < g.size(); b++) min = Math.min(min, scores[g.get(a)][g.get(b)].value());
            confidence = min;
        }
        List<String> notes = new ArrayList<>();
        Map<String, Long> perFeed = new LinkedHashMap<>();
        for (Listing l : members) perFeed.merge(l.feed(), 1L, Long::sum);
        perFeed.forEach((feed, count) -> {
            if (count > 1) notes.add("feed " + feed + " lists this event " + count + " times");
        });
        for (ReviewItem r : review) {
            if (r.kind().equals("SAME_GAME") && r.candidateEventId().equals(id))
                notes.add(r.listingId() + " may also belong here (in review)");
            if (members.stream().anyMatch(m -> m.id().equals(r.listingId())))
                notes.add("waiting for review: " + r.question());
        }
        for (Listing m : members) {
            Decision d = decisions.get(m.id());
            if (d == null) continue;
            notes.add(d.type() == Decision.Type.MERGE
                    ? m.id() + " was merged by a reviewer"
                    : m.id() + " was kept separate from " + d.targetListingId() + " by a reviewer");
        }
        for (String c : conflictNotes) if (members.stream().anyMatch(m -> c.startsWith(m.id() + " ") || c.contains(" " + m.id() + " "))) notes.add(c);

        String local = localStart(best);
        String status = best.status().name().toLowerCase() + (members.stream().anyMatch(Listing::makeup) ? " (makeup)" : "");
        List<ListingView> views = members.stream()
                .map(l -> new ListingView(l.id(), l.feed(), FeedLoader.feedName(l.feed()), l.rawTitle(), l.rawVenue(),
                        l.rawStart(), l.startUtc(),
                        l.startUtc() == null || l.venueZone() == null ? null : SHORT.format(l.startUtc().atZone(l.venueZone())),
                        l.flags()))
                .toList();
        String decision = g.size() == 1 ? "SINGLE"
                : members.stream().anyMatch(m -> humanMerged.contains(m.id())) ? "MERGED_BY_REVIEW" : "AUTO_MERGED";
        return new Event(id, decision, confidence, title(members, best), best.venueName(),
                best.startUtc(), local, status, views, List.copyOf(notes), notMerged);
    }

    private static Instant start(List<Integer> g, List<Listing> listings) {
        return g.stream().map(i -> listings.get(i).startUtc()).filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null);
    }

    private static int count(List<Event> events, String decision) {
        return (int) events.stream().filter(e -> e.decision().equals(decision)).count();
    }

    private static int indexOfOrMinus(List<Listing> listings, String id) {
        for (int i = 0; i < listings.size(); i++) if (listings.get(i).id().equals(id)) return i;
        return -1;
    }

    private static int indexOf(List<Listing> listings, String id) {
        for (int i = 0; i < listings.size(); i++) if (listings.get(i).id().equals(id)) return i;
        throw new IllegalArgumentException(id);
    }

    private static final class UnionFind {
        final int[] parent;

        UnionFind(int n) {
            parent = new int[n];
            for (int i = 0; i < n; i++) parent[i] = i;
        }

        int find(int x) {
            while (parent[x] != x) x = parent[x] = parent[parent[x]];
            return x;
        }

        void union(int a, int b) {
            parent[find(a)] = find(b);
        }
    }
}
