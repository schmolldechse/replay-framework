CREATE TYPE replay_status AS ENUM
    ('INITIALIZING', 'RECORDING', 'FINALIZING', 'AVAILABLE', 'FAILED', 'DELETING');

CREATE TYPE replay_completion_reason AS ENUM
    ('MANUAL', 'SERVER_SHUTDOWN', 'DURATION_LIMIT', 'BYTE_LIMIT', 'PACKET_LIMIT', 'SEGMENT_LIMIT');

CREATE TYPE replay_failure_code AS ENUM
    ('SERVER_CRASH', 'QUEUE_OVERFLOW', 'ADAPTER_ERROR', 'STORAGE_ERROR',
     'DATABASE_ERROR', 'CORRUPT_DATA', 'INCOMPATIBLE_ADAPTER', 'UNSUPPORTED_FORMAT',
     'INTERNAL_ERROR');

CREATE TYPE metadata_revision_operation AS ENUM ('SET', 'REMOVE', 'REPLACE');

CREATE TABLE replay (
    id UUID NOT NULL,
    title TEXT NOT NULL,
    description TEXT NOT NULL,
    status replay_status NOT NULL,
    completion_reason replay_completion_reason,
    failure_code replay_failure_code,
    failure_description TEXT,
    adapter_id TEXT NOT NULL,
    protocol_version INTEGER NOT NULL,
    format_version INTEGER NOT NULL,
    payload_version INTEGER NOT NULL,
    -- The identity in the store.json of the store that holds the artifacts;
    -- set before the first of them is written, NULL as long as there is none.
    store_id UUID,
    duration_nanos BIGINT NOT NULL DEFAULT 0,
    total_bytes BIGINT NOT NULL DEFAULT 0,
    packet_count BIGINT NOT NULL DEFAULT 0,
    segment_count BIGINT NOT NULL DEFAULT 0,
    checkpoint_count BIGINT NOT NULL DEFAULT 0,
    manifest_sha256 TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    metadata JSONB NOT NULL DEFAULT '{}',
    metadata_revision BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT replay_pk PRIMARY KEY (id),
    CONSTRAINT replay_title_not_blank CHECK (length(btrim(title)) > 0),
    CONSTRAINT replay_adapter_id_not_blank CHECK (length(btrim(adapter_id)) > 0),
    CONSTRAINT replay_versions_valid CHECK (
        protocol_version >= 0 AND format_version >= 1 AND payload_version >= 0
    ),
    CONSTRAINT replay_metrics_not_negative CHECK (
        duration_nanos >= 0 AND total_bytes >= 0 AND packet_count >= 0
        AND segment_count >= 0 AND checkpoint_count >= 0
    ),
    CONSTRAINT replay_manifest_sha256_valid CHECK (manifest_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT replay_metadata_is_object CHECK (jsonb_typeof(metadata) = 'object'),
    CONSTRAINT replay_metadata_revision_not_negative CHECK (metadata_revision >= 0),
    CONSTRAINT replay_times_in_order CHECK (
        (started_at IS NULL OR started_at >= created_at)
        AND (completed_at IS NULL OR completed_at >= created_at)
        AND (completed_at IS NULL OR started_at IS NULL OR completed_at >= started_at)
    ),
    CONSTRAINT replay_available_is_complete CHECK (
        status <> 'AVAILABLE'
        OR (completion_reason IS NOT NULL AND completed_at IS NOT NULL
            AND manifest_sha256 IS NOT NULL AND store_id IS NOT NULL)
    ),
    CONSTRAINT replay_failed_is_diagnosed CHECK (
        status <> 'FAILED'
        OR (failure_code IS NOT NULL AND failure_description IS NOT NULL AND completed_at IS NOT NULL)
    ),
    CONSTRAINT replay_completion_only_available CHECK (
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

CREATE INDEX replay_status_idx ON replay (status);
CREATE INDEX replay_created_at_idx ON replay (created_at DESC, id ASC);
CREATE INDEX replay_adapter_id_idx ON replay (adapter_id);
CREATE INDEX replay_metadata_idx ON replay USING GIN (metadata);

-- One row per change. The state a change left is not here: it is what the next
-- change replaced, or the replay row when there is none. Revision zero, the
-- state the recording left, therefore has no row of its own.
CREATE TABLE metadata_revision (
    replay_id UUID NOT NULL,
    revision BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    operation metadata_revision_operation NOT NULL,
    previous_title TEXT NOT NULL,
    previous_description TEXT NOT NULL,
    previous_metadata JSONB NOT NULL,

    CONSTRAINT metadata_revision_pk PRIMARY KEY (replay_id, revision),
    CONSTRAINT metadata_revision_replay_fk FOREIGN KEY (replay_id) REFERENCES replay (id) ON DELETE CASCADE,
    CONSTRAINT metadata_revision_positive CHECK (revision >= 1),
    CONSTRAINT metadata_revision_previous_title_not_blank CHECK (length(btrim(previous_title)) > 0),
    CONSTRAINT metadata_revision_previous_metadata_is_object CHECK (jsonb_typeof(previous_metadata) = 'object')
);

CREATE TABLE recording_lease (
    replay_id UUID NOT NULL,
    runtime_instance_id UUID NOT NULL,
    acquired_at TIMESTAMPTZ NOT NULL,
    heartbeat_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT recording_lease_pk PRIMARY KEY (replay_id),
    CONSTRAINT recording_lease_replay_fk FOREIGN KEY (replay_id) REFERENCES replay (id) ON DELETE CASCADE,
    CONSTRAINT recording_lease_times_in_order CHECK (
        heartbeat_at >= acquired_at AND expires_at > heartbeat_at
    )
);

CREATE INDEX recording_lease_expires_at_idx ON recording_lease (expires_at);
