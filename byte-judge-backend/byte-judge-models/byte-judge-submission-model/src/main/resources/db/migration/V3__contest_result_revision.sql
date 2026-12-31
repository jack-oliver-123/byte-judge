-- FR-22/23, BR-12: a monotonic per-submission result revision distinguishes the initial verdict
-- from a later effective rejudge, so the contest service can detect authoritative changes and
-- correct standings without relying on queue delivery order.
ALTER TABLE submission
    ADD COLUMN resultRevision BIGINT NOT NULL DEFAULT 1 AFTER effectiveVerdict,
    ADD KEY ix_submission_contest_official (contestId, scenario, createdAt DESC, id DESC);
