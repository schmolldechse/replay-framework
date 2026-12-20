package dev.voldechse.replayframework.format.track;

import java.util.Objects;
import java.util.Optional;

/**
 * What identifies one track within a replay. Each variant carries only the
 * identity its track type is keyed by. A replay holds at most one track per
 * key.
 */
public sealed interface TrackKey permits TrackKey.Global, TrackKey.World, TrackKey.Subject, TrackKey.BlockState {

    /** The stable namespaced type identifier that owns this key variant. */
    default TrackTypeId type() {
        return switch (this) {
            case Global ignored -> TrackTypeId.GLOBAL;
            case World ignored -> TrackTypeId.WORLD;
            case Subject ignored -> TrackTypeId.SUBJECT_STATE;
            case BlockState ignored -> TrackTypeId.BLOCK_STATE;
        };
    }

    /** The key of the single global scene track. */
    record Global() implements TrackKey {
        /** The single instance of this key. */
        public static final Global INSTANCE = new Global();
    }

    /**
     * The scene track of one world.
     *
     * @param world the namespaced world key
     */
    record World(String world) implements TrackKey {
        public World {
            TrackValidation.requireWorldKey(world);
        }
    }

    /**
     * The state track of one subject.
     *
     * @param subject the subject identity
     */
    record Subject(TrackSubject subject) implements TrackKey {
        public Subject {
            Objects.requireNonNull(subject, "subject");
        }
    }

    /**
     * The block state track of one world.
     *
     * @param world the namespaced world key
     */
    record BlockState(String world) implements TrackKey {
        public BlockState {
            TrackValidation.requireWorldKey(world);
        }
    }

    /** The key of the global scene track. */
    static Global global() {
        return Global.INSTANCE;
    }

    /** The scene track key of a world. */
    static World world(String world) {
        return new World(world);
    }

    /** The state track key of a subject. */
    static Subject subject(TrackSubject subject) {
        return new Subject(subject);
    }

    /** The block state track key of a world. */
    static BlockState blockState(String world) {
        return new BlockState(world);
    }

    /**
     * The scene track key of a frame world: the world's track, or the global
     * track when the frame belongs to no world.
     */
    static TrackKey scene(Optional<String> world) {
        Objects.requireNonNull(world, "world");
        return world.<TrackKey>map(TrackKey::world).orElseGet(TrackKey::global);
    }
}
