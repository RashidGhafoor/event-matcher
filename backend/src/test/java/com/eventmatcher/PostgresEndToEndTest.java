package com.eventmatcher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The app runs on H2 so a reviewer installs nothing. This test proves the same Flyway
 * migration and SQL work on a real PostgreSQL, and drives everything through the HTTP API.
 * Skipped (not failed) when Docker isn't available.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "matcher.data-dir=../data")
class PostgresEndToEndTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;

    @BeforeEach
    void clean() {
        db.update("DELETE FROM review_decision");
        db.update("DELETE FROM link_decision");
        db.update("DELETE FROM canonical_event");
        db.update("DELETE FROM listing");
    }

    @Test
    void migrationRanOnRealPostgres() {
        assertThat(db.queryForObject("SELECT version()", String.class)).startsWith("PostgreSQL 17");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void feedsAndMatchResultOverHttp() {
        JsonNode feeds = get("/api/feeds");
        assertThat(feeds).hasSize(3);
        int rows = 0;
        for (JsonNode f : feeds) rows += f.get("rows").size();
        assertThat(rows).isEqualTo(27);

        JsonNode summary = get("/api/events").get("summary");
        assertThat(summary.get("listings").asInt()).isEqualTo(27);
        assertThat(summary.get("events").asInt()).isEqualTo(16);
        assertThat(summary.get("reviewItems").asInt()).isEqualTo(5);
        assertThat(summary.get("links").asInt()).isEqualTo(1);

        assertThat(count("listing")).isEqualTo(27);
        assertThat(count("canonical_event")).isEqualTo(16);
        assertThat(count("event_listing")).isEqualTo(27);
        assertThat(count("event_link")).isEqualTo(1);
    }

    @Test
    void readingTheFeedsAgainNeverDuplicatesListings() {
        get("/api/events");
        get("/api/events");
        assertThat(count("listing")).isEqualTo(27);
        assertThat(count("canonical_event")).isEqualTo(16);
    }

    @Test
    void mergeIsStoredAndCanBeUndone() {
        get("/api/events");

        ResponseEntity<JsonNode> merged = post("/api/review/SM-4409", "MERGE");
        assertThat(merged.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(merged.getBody().get("summary").get("events").asInt()).isEqualTo(15);
        assertThat(merged.getBody().get("summary").get("mergedByReview").asInt()).isEqualTo(1);
        assertThat(count("review_decision")).isEqualTo(1);

        // A fresh run reads the decision back from Postgres
        assertThat(get("/api/events").get("summary").get("events").asInt()).isEqualTo(15);

        ResponseEntity<JsonNode> undone = http.exchange("/api/review/SM-4409", HttpMethod.DELETE, null, JsonNode.class);
        assertThat(undone.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(undone.getBody().get("summary").get("events").asInt()).isEqualTo(16);
        assertThat(count("review_decision")).isZero();
    }

    @Test
    void keepSeparateTakesTheItemOutOfTheQueue() {
        get("/api/events");
        JsonNode summary = post("/api/review/TS-701", "KEEP_SEPARATE").getBody().get("summary");
        assertThat(summary.get("reviewItems").asInt()).isEqualTo(4);
        assertThat(summary.get("events").asInt()).isEqualTo(16);
    }

    @Test
    void aPersonConfirmsOrRejectsTheMakeupLink() {
        get("/api/events");

        JsonNode confirmed = post("/api/links/TS-301", "CONFIRM").getBody();
        assertThat(confirmed.get("summary").get("reviewItems").asInt()).isEqualTo(4);
        assertThat(confirmed.get("links").get(0).get("confirmed").asBoolean()).isTrue();
        assertThat(confirmed.get("summary").get("events").asInt()).isEqualTo(16);   // still two events, never merged
        assertThat(db.queryForObject("SELECT confirmed FROM event_link", Boolean.class)).isTrue();

        http.exchange("/api/links/TS-301", HttpMethod.DELETE, null, JsonNode.class);
        JsonNode rejected = post("/api/links/TS-301", "REJECT").getBody();
        assertThat(rejected.get("links")).isEmpty();
        assertThat(count("event_link")).isZero();
        assertThat(count("link_decision")).isEqualTo(1);

        assertThat(post("/api/links/TS-301", "MAYBE").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/links/TS-101", "CONFIRM").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void badRequestsAreRefused() {
        get("/api/events");
        assertThat(post("/api/review/SM-4409", "MAYBE").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/review/TS-101", "MERGE").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(count("review_decision")).isZero();
    }

    @Test
    void postgresEnforcesTheConstraints() {
        get("/api/events");
        assertThatThrownBy(() -> db.update("""
                INSERT INTO listing (feed, external_id, raw_title, raw_venue, raw_start, status)
                VALUES ('A', 'TS-101', 'dup', 'dup', 'dup', 'SCHEDULED')
                """)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update(
                "INSERT INTO event_listing (event_id, listing_id) SELECT 'E02', listing_id FROM event_listing WHERE event_id = 'E01' LIMIT 1"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private JsonNode get(String path) {
        ResponseEntity<JsonNode> r = http.getForEntity(path, JsonNode.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        return r.getBody();
    }

    private ResponseEntity<JsonNode> post(String path, String decision) {
        return http.postForEntity(path, new HttpEntity<>(Map.of("decision", decision)), JsonNode.class);
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
