package dev.voldechse.replayframework.format.track;

import java.util.Objects;

/**
 * The world scope of the frames of a track. It separates the two meanings
 * that an absent world key used to conflate:
 *
 * <ul>
 *   <li>{@link GlobalScene}: scene packets that apply in every world, such as
 *       chat, the tab list or the scoreboard;</li>
 *   <li>{@link WorldBound}: packets that belong to one recorded world;</li>
 *   <li>{@link NoWorld}: state of a subject, which belongs to no world.</li>
 * </ul>
 */
public sealed interface WorldScope permits WorldScope.GlobalScene, WorldScope.WorldBound, WorldScope.NoWorld {

    /** Scene packets that apply in every world. */
    record GlobalScene() implements WorldScope {
        /** The single instance of this scope. */
        public static final GlobalScene INSTANCE = new GlobalScene();
    }

    /**
     * Packets that belong to one recorded world.
     *
     * @param world the namespaced world key
     */
    record WorldBound(String world) implements WorldScope {
        public WorldBound {
            TrackValidation.requireWorldKey(world);
        }
    }

    /** State of a subject, which belongs to no world. */
    record NoWorld() implements WorldScope {
        /** The single instance of this scope. */
        public static final NoWorld INSTANCE = new NoWorld();
    }

    /**
     * Returns whether a frame with this world property belongs to this scope.
     *
     * @param world the frame world; empty for frames that belong to no world
     * @return whether the frame is valid in this scope
     */
    default boolean accepts(Emptiness world) {
        return world.matches(this);
    }

    /** Minimal world presence used to validate frame scopes without a dependency on frame classes. */
    enum Emptiness {
        PRESENT,
        ABSENT;

        boolean matches(WorldScope scope) {
            return switch (scope) {
                case GlobalScene ignored -> this == ABSENT;
                case NoWorld ignored -> this == ABSENT;
                case WorldBound ignored -> this == PRESENT;
            };
        }
    }

    /** Validates that a world key is a non-blank, bounded UTF-8 string. */
    static String requireWorld(String world) {
        return TrackValidation.requireWorldKey(world);
    }

    /** Returns a world-bound scope. */
    static WorldBound world(String world) {
        return new WorldBound(Objects.requireNonNull(world, "world"));
    }
}
