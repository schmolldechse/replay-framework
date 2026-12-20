package dev.voldechse.replayframework.adapter.paper.argus;

import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The subjects of one watch: players and entities with state of their own
 * inside what the watch's eyes cover.
 *
 * <p>Every subject of the coverage is seen every tick, so the moment it
 * comes and goes is exact. A subject that comes into the coverage is
 * published as present and gets its complete state published, so its state
 * track is complete from then on. Its state is looked at when the server
 * changed it: a player's every tick, an entity's inventory when the server
 * says it changed. When its signature changes, only the changes since the
 * last published reading are published. A subject that leaves the coverage, or disconnects,
 * is published as gone; it is published completely again when it returns.</p>
 *
 * <p>This is the one place that decides whether a subject belongs to the
 * recording: the checkpoints and the state packets of a player's own
 * connection follow {@link #present()}.</p>
 *
 * <p>Runs on the server thread; {@link #present()} may be read from any
 * thread.</p>
 */
final class SubjectStates {

    private final ArgusPlatform platform;
    private final SubjectStateSink sink;
    private final UUID observationId;
    private final Map<TrackSubject, Published> known = new HashMap<>();
    private volatile Set<TrackSubject> present = Set.of();

    SubjectStates(ArgusPlatform platform, SubjectStateSink sink, UUID observationId) {
        this.platform = Objects.requireNonNull(platform, "platform");
        this.sink = Objects.requireNonNull(sink, "sink");
        this.observationId = Objects.requireNonNull(observationId, "observationId");
    }

    /**
     * Looks at the subjects of the coverage.
     *
     * @param changed whether the server changed an object since the last tick
     */
    void tick(RecordingScope coverage, Predicate<Object> changed) {
        sample(coverage, changed);
        present = Set.copyOf(known.keySet());
    }

    /** The subjects that belong to the recording now. */
    Set<TrackSubject> present() {
        return present;
    }

    private void sample(RecordingScope coverage, Predicate<Object> changed) {
        Map<String, List<CuboidRegion>> byWorld = new LinkedHashMap<>();
        for (CuboidRegion region : coverage.regions()) {
            byWorld.computeIfAbsent(region.world().asString(), ignored -> new ArrayList<>()).add(region);
        }
        Set<TrackSubject> seen = new HashSet<>();
        for (Map.Entry<String, List<CuboidRegion>> world : byWorld.entrySet()) {
            for (SubjectSample sample : platform.subjects(world.getKey(), world.getValue(), changed)) {
                TrackSubject subject = sample.subject().subject();
                if (!seen.add(subject)) {
                    continue;
                }
                Published previous = known.get(subject);
                if (previous != null && !sample.changed()) {
                    continue;
                }
                long signature = sample.signature().getAsLong();
                if (previous != null && previous.signature() == signature) {
                    continue;
                }
                if (previous == null) {
                    sink.presence(observationId, sample.subject(), true);
                }
                SubjectSample.Reading reading = sample.reading().get();
                List<Object> packets = previous == null
                        ? reading.packets()
                        : reading.changesSince(previous.reading());
                for (Object packet : packets) {
                    sink.state(observationId, sample.subject(), packet);
                }
                known.put(subject, new Published(sample.subject(), signature, reading));
            }
        }
        known.entrySet().removeIf(entry -> {
            boolean gone = !seen.contains(entry.getKey());
            if (gone) {
                sink.presence(observationId, entry.getValue().subject(), false);
            }
            return gone;
        });
    }

    /** The last reading published for a subject. */
    private record Published(CaptureSubject subject, long signature, SubjectSample.Reading reading) {
    }
}
