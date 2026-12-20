package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.adapter.CheckpointEncoder.CapturePoint;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.track.TrackKey;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The result of one checkpoint barrier. All tracks share the opening and
 * closing capture points; every contribution belongs to exactly one track key
 * and carries only the metadata of its type.
 *
 * @param opening the point at which state that cannot be spread was detached
 * @param closing the point at which the window ended and the checkpoint is valid
 * @param contributions the checkpoint contribution per track key
 */
public record BarrierCheckpointResult(
        CapturePoint opening,
        CapturePoint closing,
        Map<TrackKey, Contribution> contributions) {

    /** Validates the points and defensively copies the contribution map. */
    public BarrierCheckpointResult {
        Objects.requireNonNull(opening, "opening");
        Objects.requireNonNull(closing, "closing");
        Objects.requireNonNull(contributions, "contributions");
        Map<TrackKey, Contribution> copied = new LinkedHashMap<>();
        for (Map.Entry<TrackKey, Contribution> entry : contributions.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "contributions contains null key");
            Contribution contribution = Objects.requireNonNull(entry.getValue(), "contributions contains null value");
            if (!entry.getKey().equals(contribution.key())) {
                throw new IllegalArgumentException("contribution key does not match its track");
            }
            copied.put(entry.getKey(), contribution);
        }
        contributions = Map.copyOf(copied);
    }

    /** The checkpoint contribution of one track type. */
    public sealed interface Contribution permits Scene, Subject, BlockState {
        /** The key of the track receiving this contribution. */
        TrackKey key();
    }

    /**
     * Scene frames of a global or world track.
     *
     * @param key the global or world track key
     * @param frames the encoded frames
     */
    public record Scene(TrackKey key, List<RawPacketFrame> frames) implements Contribution {
        public Scene {
            Objects.requireNonNull(key, "key");
            frames = List.copyOf(Objects.requireNonNull(frames, "frames"));
        }
    }

    /**
     * Subject state frames of one subject track.
     *
     * @param key the subject track key
     * @param subject the subject metadata captured with the state
     * @param frames the encoded frames
     */
    public record Subject(TrackKey key, CaptureSubject subject, List<RawPacketFrame> frames) implements Contribution {
        public Subject {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(subject, "subject");
            frames = List.copyOf(Objects.requireNonNull(frames, "frames"));
        }
    }

    /**
     * Block state frames of one world's block state track.
     *
     * @param key the block state track key
     * @param frames the encoded frames
     */
    public record BlockState(TrackKey key, List<RawPacketFrame> frames) implements Contribution {
        public BlockState {
            Objects.requireNonNull(key, "key");
            frames = List.copyOf(Objects.requireNonNull(frames, "frames"));
        }
    }
}
