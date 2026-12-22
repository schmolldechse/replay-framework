package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.track.TrackKey;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The state of a recording's tracks at one barrier.
 *
 * <p>The frames carry no meaningful time: the core stamps them with the
 * barrier's.</p>
 *
 * @param opening the point at which state that cannot be spread was detached
 * @param closing the point at which the window ended and the checkpoint is valid
 * @param contributions at most one per track, in the order in which new tracks are created
 */
public record BarrierCheckpointResult(
        CapturePoint opening, CapturePoint closing, List<Contribution> contributions) {

    /** Validates that no track has two contributions. */
    public BarrierCheckpointResult {
        Objects.requireNonNull(opening, "opening");
        Objects.requireNonNull(closing, "closing");
        contributions = List.copyOf(Objects.requireNonNull(contributions, "contributions"));
        Set<TrackKey> keys = new HashSet<>();
        for (Contribution contribution : contributions) {
            if (!keys.add(contribution.target().key())) {
                throw new IllegalArgumentException(
                        "two checkpoint contributions for " + contribution.target().key());
            }
        }
    }

    /**
     * The complete state of one track.
     *
     * @param target the track
     * @param frames the frames that restore its state, in order
     */
    public record Contribution(TrackTarget target, List<RawPacketFrame> frames) {
        public Contribution {
            Objects.requireNonNull(target, "target");
            frames = List.copyOf(Objects.requireNonNull(frames, "frames"));
        }
    }
}
