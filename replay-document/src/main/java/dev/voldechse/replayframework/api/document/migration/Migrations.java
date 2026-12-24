package dev.voldechse.replayframework.api.document.migration;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.node.Document;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.TreeMap;

/**
 * Upgrades versioned documents step by step. The version is an integer under
 * a key, {@code version} by default, written as the first key.
 *
 * <pre>{@code
 * static final Migrations SNAPSHOTS = Migrations.builder(3)
 *         .step(1, document -> document.with("health", NumberNode.of(20)))
 *         .step(2, document -> renameKey(document, "xp", "experience"))
 *         .build();
 *
 * Document current = SNAPSHOTS.migrate(Documents.read(path));   // version 3, whatever was stored
 * }</pre>
 *
 * <p>A document newer than the current version fails with
 * {@link DocumentException.Kind#INVALID}: an older plugin must not silently
 * drop what a newer one wrote. A document without version fails with
 * {@link DocumentException.Kind#MISSING} unless
 * {@link Builder#assumeWhenAbsent(int)} is set.</p>
 */
public final class Migrations {

    /** The default version key. */
    public static final String DEFAULT_KEY = "version";

    private final String key;
    private final int current;
    private final Map<Integer, Migration> steps;
    private final OptionalInt assumed;

    private Migrations(String key, int current, Map<Integer, Migration> steps, OptionalInt assumed) {
        this.key = key;
        this.current = current;
        this.steps = Map.copyOf(steps);
        this.assumed = assumed;
    }

    /**
     * {@return a builder}
     *
     * @param current the version this code writes, at least 1
     */
    public static Builder builder(int current) {
        return new Builder(current);
    }

    /** {@return the version key} */
    public String key() {
        return key;
    }

    /** {@return the version this code writes} */
    public int current() {
        return current;
    }

    /**
     * {@return the version of a document}
     *
     * @param document a document
     * @throws DocumentException when it has none and none is assumed, or it is not a positive integer
     */
    public int versionOf(Document document) {
        Field<Integer> field = Codecs.INT.validate(version -> version > 0, "must be positive").field(key);
        if (assumed.isPresent()) {
            field = field.withDefault(assumed.getAsInt());
        }
        return document.require(field);
    }

    /**
     * {@return whether {@link #migrate(Document)} would change its version}
     *
     * @param document a document
     */
    public boolean needsMigration(Document document) {
        return versionOf(document) < current;
    }

    /**
     * {@return the document in the current version, version key first}
     *
     * @param document a document of any supported version
     * @throws DocumentException when the version is unknown or a step fails
     */
    public Document migrate(Document document) {
        int version = versionOf(document);
        if (version > current) {
            throw DocumentException.invalid("version " + version + " is newer than " + current
                    + ", the newest this version supports").within(key);
        }
        Document migrated = document.without(key);
        for (int step = version; step < current; step++) {
            Migration migration = steps.get(step);
            if (migration == null) {
                throw DocumentException.invalid("version " + version + " is too old to migrate").within(key);
            }
            try {
                migrated = Objects.requireNonNull(migration.migrate(migrated), "migration result");
            } catch (DocumentException failure) {
                throw failure;
            } catch (RuntimeException failure) {
                throw DocumentException.invalid("migration from version " + step + " failed: "
                        + (failure.getMessage() == null ? failure : failure.getMessage()), failure);
            }
        }
        return stamp(migrated);
    }

    /**
     * {@return the document with the current version as its first key}
     *
     * @param document a document in the current version
     */
    public Document stamp(Document document) {
        return Document.builder().put(key, current).putAll(document.without(key)).build();
    }

    /** Configures {@link Migrations}. Not thread-safe. */
    public static final class Builder {

        private final int current;
        private final Map<Integer, Migration> steps = new TreeMap<>();
        private String key = DEFAULT_KEY;
        private OptionalInt assumed = OptionalInt.empty();

        private Builder(int current) {
            if (current < 1) {
                throw new IllegalArgumentException("The current version must be at least 1");
            }
            this.current = current;
        }

        /**
         * {@return this builder}
         *
         * @param key the version key, {@value #DEFAULT_KEY} by default
         */
        public Builder key(String key) {
            Objects.requireNonNull(key, "key");
            if (key.isEmpty()) {
                throw new IllegalArgumentException("The version key must not be empty");
            }
            this.key = key;
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param version the version of documents written before versions existed
         */
        public Builder assumeWhenAbsent(int version) {
            if (version < 1 || version > current) {
                throw new IllegalArgumentException("The assumed version must be between 1 and " + current);
            }
            this.assumed = OptionalInt.of(version);
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param from the version the step reads, it writes {@code from + 1}
         * @param migration the step
         */
        public Builder step(int from, Migration migration) {
            Objects.requireNonNull(migration, "migration");
            if (from < 1 || from >= current) {
                throw new IllegalArgumentException("A step must start between 1 and " + (current - 1));
            }
            if (steps.putIfAbsent(from, migration) != null) {
                throw new IllegalArgumentException("Duplicate step from version " + from);
            }
            return this;
        }

        /**
         * {@return the migrations}
         *
         * @throws IllegalStateException when a step between the oldest one and the current version is missing
         */
        public Migrations build() {
            int oldest = steps.isEmpty() ? current : ((TreeMap<Integer, Migration>) steps).firstKey();
            for (int version = oldest; version < current; version++) {
                if (!steps.containsKey(version)) {
                    throw new IllegalStateException("No step from version " + version);
                }
            }
            return new Migrations(key, current, steps, assumed);
        }
    }
}
