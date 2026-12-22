package dev.voldechse.replayframework.adapter.capture;

import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.subject.SubjectSpec;
import dev.voldechse.replayframework.format.track.type.ContainerTrack;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.SubjectTrack;
import dev.voldechse.replayframework.format.track.type.TerrainTrack;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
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
            return GlobalTrack.KEY;
        }

        @Override
        public TrackSpec describe(TrackId id, Function<String, WorldDimension> dimensions) {
            return new GlobalTrack(id);
        }
    }

    /**
     * The chunks, blocks and light of one world.
     *
     * @param worldKey the namespaced world key
     */
    record Terrain(String worldKey) implements TrackTarget {
        public Terrain {
            Objects.requireNonNull(worldKey, "worldKey");
        }

        @Override
        public TrackKey key() {
            return TerrainTrack.key(worldKey);
        }

        @Override
        public TrackSpec describe(TrackId id, Function<String, WorldDimension> dimensions) {
            return new TerrainTrack(id, worldKey);
        }

        @Override
        public Optional<String> world() {
            return Optional.of(worldKey);
        }
    }

    /**
     * The scene of one world except its terrain.
     *
     * @param worldKey the namespaced world key
     */
    record World(String worldKey) implements TrackTarget {
        public World {
            Objects.requireNonNull(worldKey, "worldKey");
        }

        @Override
        public TrackKey key() {
            return WorldTrack.key(worldKey);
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
            return SubjectTrack.key(subject.subject());
        }

        @Override
        public TrackSpec describe(TrackId id, Function<String, WorldDimension> dimensions) {
            SubjectSpec spec = switch (subject.subject().kind()) {
                case PLAYER -> new SubjectSpec.Player(subject.subject().id(), subject.label());
                case ENTITY -> new SubjectSpec.Entity(
                        subject.subject().id(),
                        subject.type().orElseThrow(() -> new IllegalArgumentException(
                                "entity subject " + subject.subject().id() + " has no entity type")),
                        subject.label());
            };
            return new SubjectTrack(id, spec, List.of());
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
            return ContainerTrack.key(worldKey);
        }

        @Override
        public TrackSpec describe(TrackId id, Function<String, WorldDimension> dimensions) {
            return new ContainerTrack(id, worldKey);
        }

        @Override
        public Optional<String> world() {
            return Optional.of(worldKey);
        }
    }
}
