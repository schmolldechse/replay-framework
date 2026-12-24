package dev.voldechse.replayframework.api.metadata;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.kyori.adventure.key.Key;

/**
 * Immutable current metadata snapshot of one replay.
 *
 * <p>{@link #values()} contains the values of keys this server can decode
 * through their registered codec. {@link #unknownValues()} contains every
 * other stored value: keys that are not registered here and registered keys
 * whose stored value does not match their codec. Unknown values stay readable
 * and removable without a registration.</p>
 */
public final class ReplayMetadata {
    private final ReplayId replayId;
    private final String title;
    private final String description;
    private final long revision;
    private final Map<Key, Object> values;
    private final Map<Key, UnknownMetadataValue> unknownValues;

    /**
     * Creates an immutable metadata snapshot with typed values only.
     *
     * @param replayId replay identifier
     * @param title non-blank replay title
     * @param description non-null replay description
     * @param revision snapshot revision, starting at zero
     * @param values custom metadata values by namespaced key
     */
    public ReplayMetadata(
            ReplayId replayId,
            String title,
            String description,
            long revision,
            Map<Key, ?> values) {
        this(replayId, title, description, revision, values, Map.of());
    }

    /**
     * Creates an immutable metadata snapshot with typed and unknown values.
     *
     * @param replayId replay identifier
     * @param title non-blank replay title
     * @param description non-null replay description
     * @param revision snapshot revision, starting at zero
     * @param values typed custom metadata values by namespaced key
     * @param unknownValues values this server cannot decode, by namespaced key
     */
    public ReplayMetadata(
            ReplayId replayId,
            String title,
            String description,
            long revision,
            Map<Key, ?> values,
            Map<Key, UnknownMetadataValue> unknownValues) {
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.title = Objects.requireNonNull(title, "title");
        if (title.isBlank()) {
            throw new IllegalArgumentException("title must not be blank");
        }
        this.description = Objects.requireNonNull(description, "description");
        if (revision < 0) {
            throw new IllegalArgumentException("revision must not be negative");
        }
        Objects.requireNonNull(values, "values");
        Map<Key, Object> typedCopy = new LinkedHashMap<>();
        values.forEach((key, value) -> typedCopy.put(
                Objects.requireNonNull(key, "values key"),
                Objects.requireNonNull(value, "values value")));
        Objects.requireNonNull(unknownValues, "unknownValues");
        Map<Key, UnknownMetadataValue> unknownCopy = new LinkedHashMap<>();
        unknownValues.forEach((key, value) -> {
            Objects.requireNonNull(key, "unknownValues key");
            Objects.requireNonNull(value, "unknownValues value");
            if (!key.equals(value.key())) {
                throw new IllegalArgumentException("unknown metadata value key does not match its map key");
            }
            if (typedCopy.containsKey(key)) {
                throw new IllegalArgumentException("metadata key is both typed and unknown: " + key.asString());
            }
            unknownCopy.put(key, value);
        });
        this.revision = revision;
        this.values = Collections.unmodifiableMap(typedCopy);
        this.unknownValues = Collections.unmodifiableMap(unknownCopy);
    }

    /**
     * Returns the replay identifier.
     *
     * @return replay identifier
     */
    public ReplayId replayId() {
        return replayId;
    }

    /**
     * Returns the non-blank title.
     *
     * @return title
     */
    public String title() {
        return title;
    }

    /**
     * Returns the description.
     *
     * @return description
     */
    public String description() {
        return description;
    }

    /**
     * Returns the snapshot revision.
     *
     * @return revision
     */
    public long revision() {
        return revision;
    }

    /**
     * Returns the registered, typed custom values.
     *
     * <p>This map never contains a raw document node. Values this server cannot
     * decode through a registered key are in {@link #unknownValues()}.</p>
     *
     * @return immutable typed custom values
     */
    public Map<Key, Object> values() {
        return values;
    }

    /**
     * Returns the stored values this server cannot decode through a key.
     *
     * @return immutable unknown values by key
     */
    public Map<Key, UnknownMetadataValue> unknownValues() {
        return unknownValues;
    }

    /**
     * Returns all custom metadata keys, typed and unknown.
     *
     * @return immutable key set
     */
    public Set<Key> keys() {
        Set<Key> keys = new LinkedHashSet<>(values.keySet());
        keys.addAll(unknownValues.keySet());
        return Collections.unmodifiableSet(keys);
    }

    /**
     * Returns the keys of the values this server cannot decode.
     *
     * @return immutable unknown key set
     */
    public Set<Key> unknownKeys() {
        return Collections.unmodifiableSet(unknownValues.keySet());
    }

    /**
     * Reads one typed custom value through its key definition.
     *
     * @param key typed metadata key
     * @param <T> value type
     * @return value when present and readable
     */
    public <T> Optional<T> value(ReplayMetadataKey<T> key) {
        Objects.requireNonNull(key, "key");
        Object value = values.get(key.key());
        if (value == null) {
            return Optional.empty();
        }
        @SuppressWarnings("unchecked")
        T typedValue = (T) key.type().rawType().cast(value);
        return Optional.of(typedValue);
    }

    /**
     * Reads one stored value this server cannot decode.
     *
     * @param key metadata key
     * @return unknown value when present
     */
    public Optional<UnknownMetadataValue> unknown(Key key) {
        Objects.requireNonNull(key, "key");
        return Optional.ofNullable(unknownValues.get(key));
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ReplayMetadata that)) {
            return false;
        }
        return revision == that.revision
                && replayId.equals(that.replayId)
                && title.equals(that.title)
                && description.equals(that.description)
                && values.equals(that.values)
                && unknownValues.equals(that.unknownValues);
    }

    @Override
    public int hashCode() {
        return Objects.hash(replayId, title, description, revision, values, unknownValues);
    }
}
