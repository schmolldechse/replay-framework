package dev.voldechse.replayframework.api.contribution;

import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import java.util.Objects;
import java.util.function.Supplier;
import net.kyori.adventure.key.Key;

/**
 * Which recordings a contribution goes into, and where in them.
 *
 * @since 1.0
 */
public sealed interface ContributionScope {

    /**
     * One recording, for what belongs to no world, such as a sidebar.
     *
     * @param session the recording
     * @return the scope
     * @since 1.0
     */
    static ContributionScope recording(RecordingSession session) {
        return new Recording(session);
    }

    /**
     * One world of one recording, for entities and effects.
     *
     * @param session the recording
     * @param world the world
     * @return the scope
     * @since 1.0
     */
    static ContributionScope world(RecordingSession session, Key world) {
        return new World(session, world);
    }

    /**
     * A place: every recording whose observers cover it, also one started
     * later. The position is read once per tick on the server thread.
     *
     * @param world the world
     * @param position where the content is now
     * @return the scope
     * @since 1.0
     */
    static ContributionScope scene(Key world, Supplier<BlockPosition> position) {
        return new Scene(world, position);
    }

    /**
     * @param session the recording
     * @since 1.0
     */
    record Recording(RecordingSession session) implements ContributionScope {
        /** Requires the recording. */
        public Recording {
            Objects.requireNonNull(session, "session");
        }
    }

    /**
     * @param session the recording
     * @param world the world
     * @since 1.0
     */
    record World(RecordingSession session, Key world) implements ContributionScope {
        /** Requires both. */
        public World {
            Objects.requireNonNull(session, "session");
            Objects.requireNonNull(world, "world");
        }
    }

    /**
     * @param world the world
     * @param position where the content is now
     * @since 1.0
     */
    record Scene(Key world, Supplier<BlockPosition> position) implements ContributionScope {
        /** Requires both. */
        public Scene {
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(position, "position");
        }
    }
}
