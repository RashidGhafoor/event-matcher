-- A person can now confirm or reject a "probably rescheduled as" link from the review queue.

-- The link stays a link either way (two events, never a merge). This marks the ones a person confirmed.
ALTER TABLE event_link ADD COLUMN confirmed BOOLEAN NOT NULL DEFAULT FALSE;

-- A person's answer about a postponed game and its makeup game. Kept across runs, like review_decision.
CREATE TABLE link_decision (
    postponed_listing_id BIGINT      PRIMARY KEY REFERENCES listing (id),
    makeup_listing_id    BIGINT      NOT NULL REFERENCES listing (id),
    decision             VARCHAR(20) NOT NULL CHECK (decision IN ('CONFIRMED', 'REJECTED')),
    decided_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_link_decision_not_self CHECK (postponed_listing_id <> makeup_listing_id)
);
