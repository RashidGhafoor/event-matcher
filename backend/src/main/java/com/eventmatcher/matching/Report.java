package com.eventmatcher.matching;

public final class Report {

    private Report() {}

    public static String render(EventMatcher.Result r) {
        StringBuilder out = new StringBuilder();
        EventMatcher.Summary s = r.summary();
        out.append(String.format("%d listings -> %d events (%d auto-merged, %d merged by review, %d single), %d for review, %d reschedule links%n",
                s.listings(), s.events(), s.autoMerged(), s.mergedByReview(), s.singles(), s.reviewItems(), s.links()));
        out.append(String.format("auto-merge at >= %.2f, review from %.2f%n%n", s.autoMergeThreshold(), s.reviewThreshold()));

        for (EventMatcher.Event e : r.events()) {
            out.append(String.format("%s  %-16s %s  %s%n", e.id(), e.decision(),
                    e.confidence() == null ? "    " : String.format("%.2f", e.confidence()), e.title()));
            out.append(String.format("     %s · %s · %s%n", e.venue(), e.startLocal(), e.status()));
            for (EventMatcher.ListingView l : e.listings()) {
                out.append(String.format("       - %-8s [%s] %s | %s | %s%n", l.id(), l.feed(), l.title(), l.venue(), l.start()));
                for (String f : l.flags()) out.append("           ! ").append(f).append('\n');
            }
            for (String note : e.notes()) out.append("     note: ").append(note).append('\n');
            for (EventMatcher.NotMerged nm : e.notMerged())
                out.append("     not merged with ").append(nm.eventId()).append(": ").append(nm.reason()).append('\n');
            out.append('\n');
        }

        out.append("REVIEW QUEUE\n");
        if (r.reviewQueue().isEmpty()) out.append("  (empty)\n");
        for (EventMatcher.ReviewItem i : r.reviewQueue()) {
            out.append(String.format("  %s  %s%n", i.score() == null ? "link" : String.format("%.2f", i.score()), i.question()));
            for (String why : i.reasons()) out.append("        · ").append(why).append('\n');
        }

        out.append("\nRESCHEDULE LINKS\n");
        if (r.links().isEmpty()) out.append("  (none)\n");
        for (EventMatcher.Link l : r.links()) {
            out.append(String.format("  %s -> %s  %s%n", l.fromEventId(), l.toEventId(), l.type()));
            for (String why : l.reasons()) out.append("        · ").append(why).append('\n');
        }
        return out.toString();
    }
}
