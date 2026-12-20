package dev.voldechse.replayframework.format.track;

import java.util.Optional;

/**
 * The fachliche Beschreibung eines Tracks: seine Identität, sein Typ und die
 * Metadaten, die dieser Typ tatsächlich besitzt. Die Varianten schließen
 * ungültige Kombinationen aus; es gibt keinen gemeinsamen Optional-Feldkasten
 * für alle Track-Arten.
 */
public sealed interface TrackSpec permits GlobalTrack, WorldTrack, SubjectStateTrack, BlockStateTrack {

    /** The replay-unique identifier of the track. */
    TrackId id();

    /** The stable type identifier used by the manifest and the runtime registry. */
    TrackTypeId type();

    /** What identifies this track within the replay. */
    TrackKey key();

    /** The world scope of the frames of this track. */
    WorldScope worldScope();

    /** The directory of the track's files, relative to the replay root. */
    default String directory() {
        return id().directory();
    }

    /** The human-readable name of this track, before duplicate numbering. */
    String displayName();

    /**
     * The world every frame of this track belongs to; empty for global scene
     * and subject state tracks.
     *
     * @deprecated use {@link #worldScope()} to distinguish global scene from
     *             subject state; retained for packet codecs during migration
     */
    @Deprecated
    default Optional<String> frameWorld() {
        return switch (worldScope()) {
            case WorldScope.GlobalScene ignored -> Optional.empty();
            case WorldScope.NoWorld ignored -> Optional.empty();
            case WorldScope.WorldBound bound -> Optional.of(bound.world());
        };
    }

    /**
     * Creates a global scene track.
     *
     * @param id the track identifier
     * @return global track specification
     */
    static GlobalTrack global(TrackId id) {
        return new GlobalTrack(id);
    }

    /**
     * Creates a world scene track.
     *
     * @param id the track identifier
     * @param world the namespaced world key
     * @param dimension the dimension the world is in
     * @return world track specification
     */
    static WorldTrack world(TrackId id, String world, WorldDimension dimension) {
        return new WorldTrack(id, world, dimension);
    }

    /**
     * Creates a subject state track.
     *
     * @param id the track identifier
     * @param subject the subject metadata
     * @param presence the intervals in which the subject was part of the recording
     * @return subject state track specification
     */
    static SubjectStateTrack subjectState(TrackId id, SubjectSpec subject, java.util.List<Presence> presence) {
        return new SubjectStateTrack(id, subject, presence);
    }

    /**
     * Creates a block state track.
     *
     * @param id the track identifier
     * @param world the namespaced world key
     * @return block state track specification
     */
    static BlockStateTrack blockState(TrackId id, String world) {
        return new BlockStateTrack(id, world);
    }
}
