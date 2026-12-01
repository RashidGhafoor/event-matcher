package com.eventmatcher.repository;

import com.eventmatcher.matching.EventMatcher;
import com.eventmatcher.model.Listing;

import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Listings and review decisions are kept across runs; the match result (events, memberships, links) is replaced on every run. */
@Repository
public class MatchRepository {

    private final JdbcTemplate db;

    public MatchRepository(JdbcTemplate db) {
        this.db = db;
    }

    /** Current review decisions, keyed by the listing's feed id (e.g. "SM-4409"). */
    public Map<String, EventMatcher.Decision> decisions() {
        Map<String, EventMatcher.Decision> out = new HashMap<>();
        db.query("""
                SELECT l.external_id AS listing, t.external_id AS target, d.decision
                FROM review_decision d
                JOIN listing l ON l.id = d.listing_id
                JOIN listing t ON t.id = d.target_listing_id
                """, rs -> {
            out.put(rs.getString("listing"), new EventMatcher.Decision(rs.getString("listing"), rs.getString("target"),
                    EventMatcher.Decision.Type.valueOf(rs.getString("decision"))));
        });
        return out;
    }

    public void saveDecision(String listingExternalId, String targetExternalId, EventMatcher.Decision.Type type) {
        long listing = listingId(listingExternalId), target = listingId(targetExternalId);
        db.update("DELETE FROM review_decision WHERE listing_id = ?", listing);
        db.update("INSERT INTO review_decision (listing_id, target_listing_id, decision) VALUES (?, ?, ?)",
                listing, target, type.name());
    }

    public void deleteDecision(String listingExternalId) {
        db.update("DELETE FROM review_decision WHERE listing_id = (SELECT id FROM listing WHERE external_id = ?)",
                listingExternalId);
    }

    public void saveRun(List<Listing> listings, EventMatcher.Result result) {
        for (Listing l : listings) {
            Object[] values = {l.rawTitle(), l.rawVenue(), l.rawStart(), ts(l.startUtc()), l.venueKey(),
                    l.status().name(), l.makeup(), String.join("\n", l.flags()), l.feed(), l.id()};
            int updated = db.update("""
                    UPDATE listing SET raw_title = ?, raw_venue = ?, raw_start = ?, start_utc = ?, venue_key = ?,
                           status = ?, makeup = ?, flags = ?, last_seen_at = CURRENT_TIMESTAMP
                    WHERE feed = ? AND external_id = ?
                    """, values);
            if (updated == 0) {
                db.update("""
                        INSERT INTO listing (raw_title, raw_venue, raw_start, start_utc, venue_key, status, makeup, flags,
                                             feed, external_id)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, values);
            }
        }

        // The match result is derived data: replace it (memberships and links go with it via ON DELETE CASCADE)
        db.update("DELETE FROM canonical_event");
        for (EventMatcher.Event e : result.events()) {
            db.update("""
                    INSERT INTO canonical_event (id, decision, confidence, title, venue, start_utc, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, e.id(), e.decision(), e.confidence(), e.title(), e.venue(), ts(e.startUtc()), e.status());
            for (EventMatcher.ListingView l : e.listings()) {
                db.update("INSERT INTO event_listing (event_id, listing_id) VALUES (?, ?)", e.id(), listingId(l.id()));
            }
        }
        for (EventMatcher.Link link : result.links()) {
            db.update("INSERT INTO event_link (from_event_id, to_event_id, link_type, confirmed, reasons) VALUES (?, ?, ?, ?, ?)",
                    link.fromEventId(), link.toEventId(), link.type(), link.confirmed(), String.join("\n", link.reasons()));
        }
    }

    public List<EventMatcher.LinkDecision> linkDecisions() {
        return db.query("""
                SELECT p.external_id AS postponed, m.external_id AS makeup, d.decision
                FROM link_decision d
                JOIN listing p ON p.id = d.postponed_listing_id
                JOIN listing m ON m.id = d.makeup_listing_id
                """, (rs, i) -> new EventMatcher.LinkDecision(rs.getString("postponed"), rs.getString("makeup"),
                "CONFIRMED".equals(rs.getString("decision"))));
    }

    public void saveLinkDecision(String postponedExternalId, String makeupExternalId, boolean confirmed) {
        long postponed = listingId(postponedExternalId), makeup = listingId(makeupExternalId);
        db.update("DELETE FROM link_decision WHERE postponed_listing_id = ?", postponed);
        db.update("INSERT INTO link_decision (postponed_listing_id, makeup_listing_id, decision) VALUES (?, ?, ?)",
                postponed, makeup, confirmed ? "CONFIRMED" : "REJECTED");
    }

    public void deleteLinkDecision(String postponedExternalId) {
        db.update("DELETE FROM link_decision WHERE postponed_listing_id = (SELECT id FROM listing WHERE external_id = ?)",
                postponedExternalId);
    }

    public int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private long listingId(String externalId) {
        return db.queryForObject("SELECT id FROM listing WHERE external_id = ?", Long.class, externalId);
    }

    private static Timestamp ts(java.time.Instant i) {
        return i == null ? null : Timestamp.from(i);
    }
}
