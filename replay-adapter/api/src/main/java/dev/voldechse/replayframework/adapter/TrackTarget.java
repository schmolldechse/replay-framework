package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.format.track.BlockStateTrack;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.SubjectSpec;
import dev.voldechse.replayframework.format.track.SubjectStateTrack;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.WorldDimension;
import dev.voldechse.replayframework.format.track.WorldTrack;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * The track something belongs to, named by who captured it. Stream events
 * and checkpoint contributions use the same address, so both always reach
 * the same track.
 *
 * <p>A target knows how to describe its track, because the recording creates
 * a track when the first thing for it arrives. A new track type adds a target
 * of its own; the recording needs no change for it.</p>
 */
public interface TrackTarget {

    /** What identifies the track within the recording. */
    TrackKey key();

    /**
     * Describes the track when the recording creates it.
     *
     * @param id the ID the recording assigned
     * @param dimensions the dimension of a world by its key
     */
    TrackSpec describe(TrackId id, Function<String, WorldDimension> dimensions);

    /** The recorded world the target's frames belong to; empty when they belong to none. */
    default Optional<String> world() {
        return Optional.empty();
    }

    /** The scene that applies in every world, such as the tab list or the scoreboard. */
    record Global() implements TrackTarget {
        @Override
        public TrackKey key() {
            return TrackKey.global();
        }

        @Override
        public TrackSpec describe(TrackId id, Function<String, WorldDimension> dimensions) {
            return new GlobalTrack(id);
        }
    }

    /**
     * The scene of one world.
     *
     * @param worldKey the namespaced world key
     */
    record World(String worldKey) implements TrackTarget {
        public World {
            Objects.requireNonNull(worldKey, "worldKey");
        }

        @Override
        public TrackKey key() {
            return TrackKey.world(worldKey);
        }

        @Override
        public TrackSpec describe(TrackId id, Function<String, WorldDimension> dimensions) {
            return new WorldTrack(id, worldKey, dimensions.apply(worldKey));
        }

        @Override
        public Optional<String> world() {
            return Optional.of(worldKey);
        }
    }

    /**
     * The state of one subject.
     *
     * @param subject the subject and what a person calls it
     */
    record Subject(CaptureSubject subject) implements TrackTarget {
        public Subject {
            Objects.requireNonNull(subject, "subject");
        }

        @Override
        public TrackKey key() {
            return TrackKey.subject(subject.subject());
        }

        @Override
        public TrackSpec describe(TrackId id, Function<String, WorldDimension> dimensions) {
            SubjectSpec spec = switch (subject.subject().kind()) {
                case PLAYER -> SubjectSpec.player(subject.subject(), subject.label());
                case ENTITY -> SubjectSpec.entity(
                        subject.subject(),
                        subject.type().orElseThrow(() -> new IllegalArgumentException(
                                "entity subject " + subject.subject().id() + " has no entity type")),
                        subject.label());
            };
            return new SubjectStateTrack(id, spec, List.of());
        }
    }

    /**
     * The contents of the containers of one world.
     *
     * @param worldKey the namespaced world key
     */
    record Container(String worldKey) implements TrackTarget {
        public Container {
            Objects.requireNonNull(worldKey, "worldKey");
        }

        @Override
        public TrackKey key() {
            return TrackKey.blockState(worldKey);
        }

        @Override
        public TrackSpec describe(TrackId id, Function<String, WorldDimension> dimensions) {
            return new BlockStateTrack(id, worldKey);
        }

        @Override
        public Optional<String> world() {
            return Optional.of(worldKey);
        }
    }
}
