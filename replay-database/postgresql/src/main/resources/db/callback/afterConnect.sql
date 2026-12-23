-- Flyway runs this on every connection it opens for a migration.
--
-- A statement has as long as it needs. But it must not wait long for a table
-- that a running server uses: everybody who asks for the table after it would
-- wait as well.
SET statement_timeout = 0;
SET lock_timeout = '10s';
