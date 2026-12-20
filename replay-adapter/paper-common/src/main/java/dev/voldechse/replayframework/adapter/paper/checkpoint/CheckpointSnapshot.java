package dev.voldechse.replayframework.adapter.paper.checkpoint;

import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.CheckpointEncoder.CapturePoint;
import dev.voldechse.replayframework.format.track.TrackKey;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Detached state of one checkpoint barrier, separated by the track
 * contribution it belongs to.
 *
 * <p>Scene packets are native packets together with their blueprint metadata;
 * subject and block state packets are native packet objects encoded by the
 * version's {@link CheckpointCodec}.</p>
 *
 * @param opening the point at which state that cannot be spread was detached
 * @param closing the point at which the last chunk was detached; the
 *                checkpoint describes the state here once the frames of the
 *                window are folded in
 * @param tracks the detached result of each requested track
 */
public record CheckpointSnapshot(
        CapturePoint opening,
        CapturePoint closing,
        Map<TrackKey, TaskResult> tracks) {

    /** Validates and copies the detached results. */
    public CheckpointSnapshot {
        Objects.requireNonNull(opening, "opening");
        Objects.requireNonNull(closing, "closing");
        Objects.requireNonNull(tracks, "tracks");
        Map<TrackKey, TaskResult> copied = new LinkedHashMap<>();
        for (Map.Entry<TrackKey, TaskResult> entry : tracks.entrySet()) {
            copied.put(
                    Objects.requireNonNull(entry.getKey(), "tracks contains null key"),
                    Objects.requireNonNull(entry.getValue(), "tracks contains null result"));
        }
        tracks = Map.copyOf(copied);
    }

    /** The detached result of one track task. */
    public sealed interface TaskResult permits Scene, Subjects, Blocks {
    }

    /** Native scene packets of a global or world track. */
    public record Scene(List<PacketBlueprint> packets) implements TaskResult {
        public Scene {
            packets = List.copyOf(Objects.requireNonNull(packets, "packets"));
        }
    }

    /** Native state packets of one subject; they belong to no world. */
    public record Subjects(CaptureSubject subject, List<Object> packets) implements TaskResult {
        public Subjects {
            Objects.requireNonNull(subject, "subject");
            packets = List.copyOf(Objects.requireNonNull(packets, "packets"));
        }
    }

    /** Native state packets of the blocks of one world. */
    public record Blocks(String world, List<Object> packets) implements TaskResult {
        public Blocks {
            Objects.requireNonNull(world, "world");
            packets = List.copyOf(Objects.requireNonNull(packets, "packets"));
        }
    }

    /**
     * The complete state of one subject with its capture metadata.
     *
     * @param subject the subject and its display metadata
     * @param packets native state packets
     */
    public record Subject(CaptureSubject subject, List<Object> packets) {
        public Subject {
            Objects.requireNonNull(subject, "subject");
            packets = List.copyOf(Objects.requireNonNull(packets, "packets"));
        }
    }
}
