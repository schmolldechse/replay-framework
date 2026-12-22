package dev.voldechse.replayframework.format.checkpoint;

import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.internal.FrameCodec;
import java.util.ArrayList;
import java.util.List;

/**
 * What restores one track at a checkpoint barrier. Its time is that of the
 * barrier in the manifest.
 *
 * <p>The state is read over a window of ticks, while the recording goes on.
 * What was captured meanwhile follows it, so that both together describe the
 * moment the window closed. Where several tracks are restored together, the
 * states of all of them come first: a packet of one track's window may refer
 * to the state of another.</p>
 *
 * @param ordinal the ordinal of the barrier
 * @param state the packets that restore the state, in the order they are applied; they have no time
 * @param window what was captured while the state was read, in capture order; its
 *               time counts from the opening of the window
 */
public record ReplayCheckpoint(int ordinal, List<RawPacketFrame> state, List<RawPacketFrame> window) {

    /** Validates the order of the window. */
    public ReplayCheckpoint {
        if (ordinal < 0) {
            throw new IllegalArgumentException("ordinal must not be negative");
        }
        state = List.copyOf(state);
        window = List.copyOf(window);
        if (!FrameCodec.ordered(window)) {
            throw new IllegalArgumentException("the window must be ordered by time, server tick and sequence");
        }
    }

    /** The checkpoint of a track that had nothing at the barrier. */
    public static ReplayCheckpoint empty(int ordinal) {
        return new ReplayCheckpoint(ordinal, List.of(), List.of());
    }

    /** Whether the track had nothing at the barrier. */
    public boolean isEmpty() {
        return state.isEmpty() && window.isEmpty();
    }

    /** Everything that restores the track, in the order it is applied. */
    public List<RawPacketFrame> frames() {
        List<RawPacketFrame> frames = new ArrayList<>(state.size() + window.size());
        frames.addAll(state);
        frames.addAll(window);
        return frames;
    }
}
