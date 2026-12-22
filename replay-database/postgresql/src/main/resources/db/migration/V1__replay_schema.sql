CREATE TYPE replay_status AS ENUM
  ('INITIALIZING', 'RECORDING', 'FINALIZING', 'AVAILABLE', 'FAILED', 'DELETING');

CREATE TYPE replay_completion_reason AS ENUM
  ('MANUAL', 'SERVER_SHUTDOWN', 'DURATION_LIMIT', 'BYTE_LIMIT', 'PACKET_LIMIT', 'SEGMENT_LIMIT');

CREATE TYPE replay_failure_code AS ENUM
  ('SERVER_CRASH', 'QUEUE_OVERFLOW', 'ADAPTER_ERROR', 'STORAGE_ERROR',
   'DATABASE_ERROR', 'CORRUPT_DATA', 'INCOMPATIBLE_ADAPTER', 'UNSUPPORTED_FORMAT',
   'INTERNAL_ERROR');

CREATE TYPE replay_metadata_revision_operation AS ENUM ('SET', 'REMOVE', 'REPLACE');

CREATE TABLE replay (
    id UUID PRIMARY KEY,
    title TEXT NOT NULL CHECK (length(btrim(title)) > 0),
    description TEXT NOT NULL,
    status replay_status NOT NULL,
    completion_reason replay_completion_reason,
    failure_code replay_failure_code,
    failure_description TEXT,
    adapter_id TEXT NOT NULL CHECK (length(btrim(adapter_id)) > 0),
    protocol_version INTEGER NOT NULL CHECK (protocol_version >= 0),
    format_version INTEGER NOT NULL CHECK (format_version >= 1),
    payload_version INTEGER NOT NULL CHECK (payload_version >= 0),
    -- The identity in the store.json of the store that holds the artifacts;
    -- set before the first of them is written, NULL as long as there is none.
    store_id UUID,
    duration_nanos BIGINT NOT NULL DEFAULT 0 CHECK (duration_nanos >= 0),
    total_bytes BIGINT NOT NULL DEFAULT 0 CHECK (total_bytes >= 0),
    packet_count BIGINT NOT NULL DEFAULT 0 CHECK (packet_count >= 0),
    segment_count BIGINT NOT NULL DEFAULT 0 CHECK (segment_count >= 0),
    checkpoint_count BIGINT NOT NULL DEFAULT 0 CHECK (checkpoint_count >= 0),
    manifest_sha256 TEXT CHECK (manifest_sha256 ~ '^[0-9a-f]{64}$'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb
        CHECK (jsonb_typeof(metadata) = 'object'),
    metadata_revision BIGINT NOT NULL DEFAULT 0
        CHECK (metadata_revision >= 0),
    entity_version BIGINT NOT NULL DEFAULT 0
        CHECK (entity_version >= 0),
    CONSTRAINT replay_time_order CHECK (
        (started_at IS NULL OR started_at >= created_at)
        AND (completed_at IS NULL OR completed_at >= created_at)
        AND (completed_at IS NULL OR started_at IS NULL OR completed_at >= started_at)
    ),
    CONSTRAINT replay_available_complete CHECK (
        status <> 'AVAILABLE'
        OR (completion_reason IS NOT NULL AND completed_at IS NOT NULL
            AND manifest_sha256 IS NOT NULL AND store_id IS NOT NULL)
    ),
    CONSTRAINT replay_failed_diagnosed CHECK (
        status <> 'FAILED'
        OR (failure_code IS NOT NULL AND failure_description IS NOT NULL AND completed_at IS NOT NULL)
    ),
    CONSTRAINT replay_completion_only_published CHECK (
        completion_reason IS NULL OR status IN ('AVAILABLE', 'DELETING')
    ),
    CONSTRAINT replay_failure_only_failed CHECK (
        -- A failed replay can be deleted and keeps its failure meanwhile.
        failure_code IS NULL OR status IN ('FAILED', 'DELETING')
    ),
    CONSTRAINT replay_store_after_recording CHECK (
        store_id IS NULL OR status NOT IN ('INITIALIZING', 'RECORDING')
    )
);

-- One row per change. The state a change left is not here: it is what the next
-- change replaced, or the replay row when there is none. Revision zero, the
-- state the recording left, therefore has no row of its own.
CREATE TABLE metadata_revision (
    replay_id UUID NOT NULL REFERENCES replay(id) ON DELETE CASCADE,
    revision BIGINT NOT NULL CHECK (revision >= 1),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    operation replay_metadata_revision_operation NOT NULL,
    previous JSONB NOT NULL,
    PRIMARY KEY (replay_id, revision),
    CONSTRAINT metadata_revision_previous_shape CHECK (
        jsonb_typeof(previous) = 'object'
        AND previous ? 'title'
        AND jsonb_typeof(previous -> 'title') = 'string'
        AND length(btrim(previous ->> 'title')) > 0
        AND previous ? 'description'
        AND jsonb_typeof(previous -> 'description') = 'string'
        AND previous ? 'values'
        AND jsonb_typeof(previous -> 'values') = 'object'
    )
);

CREATE TABLE recording_lease (
    replay_id UUID PRIMARY KEY REFERENCES replay(id) ON DELETE CASCADE,
    runtime_instance_id UUID NOT NULL,
    acquired_at TIMESTAMPTZ NOT NULL,
    heartbeat_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    entity_version BIGINT NOT NULL DEFAULT 0 CHECK (entity_version >= 0),
    CONSTRAINT recording_lease_time_order CHECK (
        heartbeat_at >= acquired_at AND expires_at > heartbeat_at
    )
);

CREATE INDEX replay_status_idx ON replay (status);
CREATE INDEX replay_created_at_idx ON replay (created_at DESC, id ASC);
CREATE INDEX replay_adapter_idx ON replay (adapter_id);
CREATE INDEX replay_metadata_gin_idx ON replay USING GIN (metadata);

CREATE INDEX recording_lease_expiry_idx
    ON recording_lease (expires_at);

CREATE INDEX recording_lease_runtime_idx
    ON recording_lease (runtime_instance_id);
