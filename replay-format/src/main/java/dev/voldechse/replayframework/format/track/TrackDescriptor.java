package dev.voldechse.replayframework.format.track;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.regex.Pattern;

/**
 * One track of a replay: a time-ordered stream of frames with its own
 * index, segments and checkpoints.
 *
 * <p>What all frames of a track share is stored here once instead of on
 * every frame: the world of a {@link TrackKind#WORLD} or
 * {@link TrackKind#BLOCK_STATE} track, the subject of a
 * {@link TrackKind#STATE} track, and the protocol phase, which is
 * {@link dev.voldechse.replayframework.format.PacketPhase#PLAY} for every track.</p>
 *
 * @param id small, replay-unique identifier; also the directory name
 * @param kind what the track records
 * @param world the world of a {@code WORLD} or {@code BLOCK_STATE} track, empty otherwise
 * @param subject the subject of a {@code STATE} track, empty otherwise
 * @param label the name a person gave the subject, such as a player's name or
 *              the custom name of an entity; empty when nobody named it and for
 *              tracks of a world
 * @param type the type of an entity subject, such as {@code minecraft:chest_minecart};
 *             empty for every other track
 * @param dimension the dimension of a {@code WORLD} track's world, empty for every other track
 * @param presence when the subject of a {@code STATE} track was part of the recording, in
 *                 time order; empty for every other track. State read at a time outside
 *                 every interval is not the subject's: it was not recorded then
 */
public record TrackDescriptor(
        int id,
        TrackKind kind,
        Optional<String> world,
        Optional<TrackSubject> subject,
        String label,
        Optional<String> type,
        Optional<WorldDimension> dimension,
        List<Presence> presence) {

    private static final Pattern TYPE = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    /** Longest label in UTF-8 bytes. */
    public static final int MAX_LABEL_LENGTH = 256;

    /** Validates the label and that world and subject match what the kind is keyed by. */
    public TrackDescriptor {
        if (id < 0) {
            throw new IllegalArgumentException("track id must not be negative");
        }
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(dimension, "dimension");
        presence = List.copyOf(Objects.requireNonNull(presence, "presence"));
        if (label.getBytes(StandardCharsets.UTF_8).length > MAX_LABEL_LENGTH) {
            throw new IllegalArgumentException("track label is too long");
        }
        if (type.isPresent()) {
            if (subject.isEmpty() || subject.get().kind() != TrackSubject.Kind.ENTITY) {
                throw new IllegalArgumentException("only the track of an entity has a type");
            }
            if (!TYPE.matcher(type.get()).matches()) {
                throw new IllegalArgumentException("track type is not an identifier");
            }
        }
        if (dimension.isPresent() != (kind == TrackKind.WORLD)) {
            throw new IllegalArgumentException("exactly the track of a world has a dimension");
        }
        if (!presence.isEmpty() && kind != TrackKind.STATE) {
            throw new IllegalArgumentException("only the track of a subject has a presence");
        }
        for (int index = 1; index < presence.size(); index++) {
            if (presence.get(index - 1).untilNanos().isEmpty()
                    || presence.get(index).fromNanos() < presence.get(index - 1).untilNanos().getAsLong()) {
                throw new IllegalArgumentException("presence intervals must be in time order and apart");
            }
        }
        // The key checks world and subject against what the kind is keyed by.
        new TrackKey(kind, world, subject);
    }

    /**
     * A stretch of time in which a subject was part of the recording.
     *
     * @param fromNanos replay time at which it became part of it
     * @param untilNanos replay time at which it left, exclusive; empty when it
     *                   stayed to the end of the recording
     */
    public record Presence(long fromNanos, OptionalLong untilNanos) {
        public Presence {
            Objects.requireNonNull(untilNanos, "untilNanos");
            if (fromNanos < 0L || (untilNanos.isPresent() && untilNanos.getAsLong() < fromNanos)) {
                throw new IllegalArgumentException("presence must start at zero or later and not end before it starts");
            }
        }

        /** Whether the subject was part of the recording at a replay time. */
        public boolean contains(long nanos) {
            return nanos >= fromNanos && (untilNanos.isEmpty() || nanos < untilNanos.getAsLong());
        }
    }

    /** The interval of the presence that contains a replay time, when there is one. */
    public Optional<Presence> presenceAt(long nanos) {
        return presence.stream().filter(interval -> interval.contains(nanos)).findFirst();
    }

    /** This descriptor with the given presence. */
    public TrackDescriptor withPresence(List<Presence> next) {
        return new TrackDescriptor(id, kind, world, subject, label, type, dimension, next);
    }

    /** What identifies this track within its replay. */
    public TrackKey key() {
        return new TrackKey(kind, world, subject);
    }

    /** Creates the block state track of one world. */
    public static TrackDescriptor blockState(int id, String world) {
        return TrackKey.blockState(world).describe(id, "");
    }

    /** Creates the global track. */
    public static TrackDescriptor global(int id) {
        return TrackKey.global().describe(id, "");
    }

    /** Creates the track of one world, which was in the given dimension. */
    public static TrackDescriptor world(int id, String world, WorldDimension dimension) {
        return TrackKey.world(world).describe(id, dimension);
    }

    /** Creates the state track of one subject. */
    public static TrackDescriptor state(int id, TrackSubject subject, String label) {
        return TrackKey.state(subject).describe(id, label);
    }

    /** Creates the state track of one entity with its type. */
    public static TrackDescriptor state(int id, TrackSubject subject, String type, String label) {
        return TrackKey.state(subject).describe(id, label, type);
    }

    /** The world every frame of this track belongs to; empty for global and subject state tracks. */
    public Optional<String> frameWorld() {
        return world;
    }

    /** The directory of the track's files, relative to the replay root. */
    public String directory() {
        return "tracks/" + id;
    }
}
