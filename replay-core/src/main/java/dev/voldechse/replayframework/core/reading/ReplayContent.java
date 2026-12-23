package dev.voldechse.replayframework.core.reading;

import dev.voldechse.replayframework.adapter.content.RecordedContent;
import dev.voldechse.replayframework.adapter.replay.ReplayPackets;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.RecordedPlayer;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import dev.voldechse.replayframework.core.reading.moment.ContainerStates;
import dev.voldechse.replayframework.core.reading.moment.SubjectStates;
import dev.voldechse.replayframework.core.reading.moment.WorldScenes;
import dev.voldechse.replayframework.core.reading.track.PositionReaders;
import dev.voldechse.replayframework.core.reading.track.TrackReader;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.SubjectTrack;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.key.Key;

/**
 * An opened replay and what it says at any position. Everything that is known
 * of the content of a replay is asked here, by a playback for what its viewer
 * is not shown and by a plugin without any viewer. Questions block.
 *
 * <p>It holds memory only. Once the replay is deleted it forgets what it read
 * and every question fails with {@link ReplayNotFoundException}.</p>
 */
public final class ReplayContent {

    private final ReplayId id;
    private final Instant startedAt;
    private final Duration duration;
    private final Map<String, RecordedWorld> worlds;
    private final Map<UUID, RecordedSubject> subjects;
    private final MissingEntries missing;
    /** What was read so far; {@code null} once the replay is deleted. */
    private volatile Reading reading;

    /**
     * @param replay the stored replay
     * @param packets its packets
     * @param missing collects what the packets refer to and this server lacks
     */
    ReplayContent(StoredReplay replay, ReplayPackets packets, MissingEntries missing) {
        ReplayManifest manifest = replay.manifest();
        this.id = replay.id();
        this.startedAt = replay.verified().startedAt();
        this.duration = Duration.ofNanos(manifest.durationNanos());
        this.worlds = worlds(manifest);
        this.subjects = subjects(manifest);
        this.missing = Objects.requireNonNull(missing, "missing");
        RecordedContent content = packets.content();
        PositionReaders positions = new PositionReaders(manifest, replay::track);
        this.reading = new Reading(
                replay,
                packets,
                new WorldScenes(manifest, content, positions),
                new SubjectStates(manifest, content, positions),
                new ContainerStates(manifest, content, positions));
    }

    /** What reads the replay, and the parts of it that were read last. */
    private record Reading(
            StoredReplay replay,
            ReplayPackets packets,
            WorldScenes scenes,
            SubjectStates subjects,
            ContainerStates containers) {
    }

    /** The replay's ID. */
    public ReplayId id() {
        return id;
    }

    /** The time of position zero. */
    public Instant startedAt() {
        return startedAt;
    }

    /** The length of the replay. */
    public Duration duration() {
        return duration;
    }

    /** The recorded worlds by their key, in the order of their tracks. */
    public Map<String, RecordedWorld> worlds() {
        return worlds;
    }

    /** The subjects the replay has a track of. */
    public Collection<RecordedSubject> subjects() {
        return subjects.values();
    }

    /** Adds its subject to an entity, when the recording has a track for it. */
    public RecordedEntity withSubject(RecordedEntity entity) {
        RecordedSubject subject = subjects.get(entity.id());
        return subject == null ? entity : entity.withSubject(Optional.of(subject));
    }

    /** The replay's manifest. */
    public ReplayManifest manifest() {
        return reading().replay().manifest();
    }

    /** The packets of the replay. */
    public ReplayPackets packets() {
        return reading().packets();
    }

    /** What the replay refers to and this server lacks, as far as it was read. */
    public Set<MissingEntry> missingEntries() {
        return missing.soFar();
    }

    /** The reader of a track. */
    public TrackReader track(TrackSpec track) throws IOException {
        return ask(read -> read.replay().track(track));
    }

    /** Every player the replay knows at a position, with its location in whichever world it is. */
    public List<RecordedPlayer> players(Duration position) throws IOException {
        return ask(read -> read.scenes().players(position));
    }

    /** Every entity of a world at a position; none when the replay does not have the world. */
    public List<RecordedEntity> entities(String world, Duration position) throws IOException {
        return ask(read -> read.scenes().entities(world, position)).stream().map(this::withSubject).toList();
    }

    /** The state of a subject at a position; empty while it was not part of the recording. */
    public Optional<SubjectState> state(RecordedSubject subject, Duration position) throws IOException {
        return ask(read -> read.subjects().state(subject, position));
    }

    /** The contents of a container at a position; empty when there is none. */
    public Optional<SubjectState> container(String world, BlockPosition block, Duration position) throws IOException {
        return ask(read -> read.containers().contents(world, block, position));
    }

    /** Forgets what was read, because the replay is deleted. */
    void drop() {
        reading = null;
    }

    private Reading reading() {
        Reading current = reading;
        if (current == null) {
            throw new ReplayNotFoundException(id);
        }
        return current;
    }

    /** Asks what was read. A question that fails because the replay is deleted meanwhile says so. */
    private <T> T ask(Question<T> question) throws IOException {
        Reading current = reading();
        try {
            return question.answer(current);
        } catch (IOException | RuntimeException failure) {
            if (reading == null) {
                throw new ReplayNotFoundException(id);
            }
            throw failure;
        }
    }

    @FunctionalInterface
    private interface Question<T> {
        T answer(Reading reading) throws IOException;
    }

    private static Map<String, RecordedWorld> worlds(ReplayManifest manifest) {
        Map<String, RecordedWorld> worlds = new LinkedHashMap<>();
        for (TrackSpec track : manifest.tracks()) {
            if (track instanceof WorldTrack world) {
                worlds.put(world.world(), new RecordedWorld(
                        Key.key(world.world()),
                        world.dimension().type(), world.dimension().minY(), world.dimension().height()));
            }
        }
        return Collections.unmodifiableMap(worlds);
    }

    private static Map<UUID, RecordedSubject> subjects(ReplayManifest manifest) {
        Map<UUID, RecordedSubject> subjects = new LinkedHashMap<>();
        for (TrackSpec track : manifest.tracks()) {
            if (track instanceof SubjectTrack subject) {
                RecordedSubject recorded = SubjectStates.recorded(subject.subject().identity());
                subjects.put(recorded.id(), recorded);
            }
        }
        return Collections.unmodifiableMap(subjects);
    }
}
