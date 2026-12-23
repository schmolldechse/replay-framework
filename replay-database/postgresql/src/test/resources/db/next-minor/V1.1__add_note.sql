-- What a later version might add. Older servers never ask for it.
CREATE TABLE replay_note (
    replay_id UUID PRIMARY KEY REFERENCES replay(id) ON DELETE CASCADE,
    note TEXT NOT NULL
);

-- Stands for work on a large table.
SELECT pg_sleep(2);
