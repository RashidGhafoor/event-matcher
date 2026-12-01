-- Event matcher schema. Runs on H2 (PostgreSQL mode) and on PostgreSQL unchanged.
--
-- listing, review_decision: kept across runs (what partners sent, what humans decided).
-- canonical_event, event_listing, event_link: the latest match result, rebuilt on each run.

-- One row per partner listing, raw values kept next to the normalised ones.
CREATE TABLE listing (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    feed          VARCHAR(10)   NOT NULL,
    external_id   VARCHAR(64)   NOT NULL,
    raw_title     VARCHAR(500)  NOT NULL,
    raw_venue     VARCHAR(200)  NOT NULL,
    raw_start     VARCHAR(100)  NOT NULL,
    start_utc     TIMESTAMP WITH TIME ZONE,            -- null when no time could be worked out
    venue_key     VARCHAR(64),                         -- null when the venue is not in the alias list
    status        VARCHAR(20)   NOT NULL CHECK (status IN ('SCHEDULED', 'POSTPONED')),
    makeup        BOOLEAN       NOT NULL DEFAULT FALSE,
    flags         VARCHAR(4000),                       -- every guess made while normalising
    first_seen_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_seen_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- A partner's listing is stored once, however often the feed is re-read.
    -- Re-reading updates the row instead of creating a duplicate.
    CONSTRAINT uq_listing_feed_external_id UNIQUE (feed, external_id)
);

-- One row per real-world event in the latest match result.
CREATE TABLE canonical_event (
    id          VARCHAR(16)   PRIMARY KEY,             -- E01, E02, ... (stable only within one run)
    decision    VARCHAR(20)   NOT NULL CHECK (decision IN ('AUTO_MERGED', 'MERGED_BY_REVIEW', 'SINGLE')),
    confidence  NUMERIC(3, 2) CHECK (confidence BETWEEN 0 AND 1),   -- null for a single listing
    title       VARCHAR(500)  NOT NULL,
    venue       VARCHAR(200)  NOT NULL,
    start_utc   TIMESTAMP WITH TIME ZONE,
    status      VARCHAR(40)   NOT NULL,
    matched_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Which listings make up which event.
CREATE TABLE event_listing (
    event_id    VARCHAR(16) NOT NULL REFERENCES canonical_event (id) ON DELETE CASCADE,
    listing_id  BIGINT      NOT NULL REFERENCES listing (id),
    PRIMARY KEY (event_id, listing_id),
    -- A listing belongs to at most one event: the database itself refuses a double merge.
    CONSTRAINT uq_event_listing_listing UNIQUE (listing_id)
);

-- "Probably rescheduled as": a postponed event linked to its likely makeup game, never merged.
CREATE TABLE event_link (
    from_event_id VARCHAR(16)  NOT NULL REFERENCES canonical_event (id) ON DELETE CASCADE,
    to_event_id   VARCHAR(16)  NOT NULL REFERENCES canonical_event (id) ON DELETE CASCADE,
    link_type     VARCHAR(40)  NOT NULL CHECK (link_type IN ('PROBABLY_RESCHEDULED_AS')),
    reasons       VARCHAR(2000),
    PRIMARY KEY (from_event_id, to_event_id, link_type),
    CONSTRAINT ck_event_link_not_self CHECK (from_event_id <> to_event_id)
);

-- A human's answer to a review item. It points at listings, not at E01-style ids,
-- because event ids are rebuilt on every run while listings are permanent.
CREATE TABLE review_decision (
    listing_id        BIGINT      PRIMARY KEY REFERENCES listing (id),   -- one current decision per listing
    target_listing_id BIGINT      NOT NULL REFERENCES listing (id),      -- a listing of the event it was compared with
    decision          VARCHAR(20) NOT NULL CHECK (decision IN ('MERGE', 'KEEP_SEPARATE')),
    decided_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_review_decision_not_self CHECK (listing_id <> target_listing_id)
);

CREATE INDEX ix_listing_start_utc ON listing (start_utc);
