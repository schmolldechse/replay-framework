package dev.voldechse.replayframework.format.track;

import java.util.Optional;

/**
 * The description of one track: what identifies it and what its type says
 * about it. Every type has a class of its own with exactly the values it
 * needs, and a {@link TrackType} that says how they are written.
 */
public interface TrackSpec {

    /** The identifier of the track, unique within its replay. */
    TrackId id();

    /** The type of the track. */
    TrackType<?> type();

    /** What identifies the track within its replay. */
    TrackKey key();

    /**
     * The name a person reads, before
     * {@link dev.voldechse.replayframework.format.track.type.TrackNames} tells
     * equal ones apart.
     */
    String displayName();

    /** The recorded world the track belongs to; empty when it belongs to none. */
    default Optional<String> recordedWorld() {
        return Optional.empty();
    }

    /** The directory of the track's files, relative to the replay root. */
    default String directory() {
        return id().directory();
    }
}
