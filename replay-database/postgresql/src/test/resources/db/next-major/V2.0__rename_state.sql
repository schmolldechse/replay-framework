-- Servers of version 1 ask for the old name.
ALTER TYPE replay_status RENAME VALUE 'FAILED' TO 'BROKEN';
