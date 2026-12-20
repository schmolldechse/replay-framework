package dev.voldechse.replayframework.format.track;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Stable, namespaced identifier of a track type. Built-in track types use the
 * {@code replay} namespace; other namespaces are reserved for future
 * extension track types.
 *
 * @param value the namespaced identifier, such as {@code replay:world}
 */
public record TrackTypeId(String value) {

    private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    /** Namespaced track type of the single world-wide scene track. */
    public static final TrackTypeId GLOBAL = new TrackTypeId("replay:global");
    /** Namespaced track type of one world's scene track. */
    public static final TrackTypeId WORLD = new TrackTypeId("replay:world");
    /** Namespaced track type of one subject's state track. */
    public static final TrackTypeId SUBJECT_STATE = new TrackTypeId("replay:subject_state");
    /** Namespaced track type of one world's container state track. */
    public static final TrackTypeId BLOCK_STATE = new TrackTypeId("replay:block_state");

    /** Validates the namespaced identifier syntax. */
    public TrackTypeId {
        Objects.requireNonNull(value, "value");
        if (!IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("track type is not a namespaced identifier: " + value);
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
