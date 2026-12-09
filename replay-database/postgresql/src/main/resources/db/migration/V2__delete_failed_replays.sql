-- A failed replay can be deleted, so it keeps its failure while it is DELETING.
ALTER TABLE replay DROP CONSTRAINT replay_failure_only_failed;
ALTER TABLE replay ADD CONSTRAINT replay_failure_only_failed CHECK (
    failure_code IS NULL OR status IN ('FAILED', 'DELETING')
);
