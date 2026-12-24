package dev.voldechse.replayframework.format.checkpoint;

import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.internal.FrameCodec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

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
 * <p>A state consists of parts. Most parts of a large state, such as the
 * chunks of a world, are the same at one barrier as at the one before. A
 * checkpoint may therefore name an earlier one as its base: it lists all of
 * its parts, but holds only those that differ, and {@link #on} puts them
 * together. A base has no base of its own, so a checkpoint takes at most two
 * reads.</p>
 *
 * @param ordinal the ordinal of the barrier
 * @param base the ordinal of the checkpoint that has the parts this one only names, empty when it holds all
 * @param state the parts of the state, in the order they are applied
 * @param window what was captured while the state was read, in capture order, its
 *               time counts from the opening of the window
 */
public record ReplayCheckpoint(
        int ordinal, OptionalInt base, List<StatePart> state, List<RawPacketFrame> window) {

    /** Validates the base, the parts and the order of the window. */
    public ReplayCheckpoint {
        if (ordinal < 0) {
            throw new IllegalArgumentException("ordinal must not be negative");
        }
        if (base.isPresent() && (base.getAsInt() < 0 || base.getAsInt() >= ordinal)) {
            throw new IllegalArgumentException("a base is an earlier checkpoint");
        }
        state = List.copyOf(state);
        window = List.copyOf(window);
        Set<Long> keys = new HashSet<>();
        for (StatePart part : state) {
            if (!keys.add(part.key())) {
                throw new IllegalArgumentException("two parts have the key " + part.key());
            }
            if (part.unchanged() && base.isEmpty()) {
                throw new IllegalArgumentException("a part without packets needs a base");
            }
        }
        if (!FrameCodec.ordered(window)) {
            throw new IllegalArgumentException("the window must be ordered by time, server tick and sequence");
        }
    }

    /** A checkpoint that holds its whole state. */
    public ReplayCheckpoint(int ordinal, List<StatePart> state, List<RawPacketFrame> window) {
        this(ordinal, OptionalInt.empty(), state, window);
    }

    /** The checkpoint of a track that had nothing at the barrier. */
    public static ReplayCheckpoint empty(int ordinal) {
        return new ReplayCheckpoint(ordinal, List.of(), List.of());
    }

    /** Whether the track had nothing at the barrier. */
    public boolean isEmpty() {
        return state.isEmpty() && window.isEmpty();
    }

    /**
     * This checkpoint with the parts it only names taken from its base.
     *
     * @param complete the checkpoint {@link #base()} names
     * @throws IllegalArgumentException when it is another one, or lacks a part
     */
    public ReplayCheckpoint on(ReplayCheckpoint complete) {
        if (base.isEmpty() || complete.ordinal != base.getAsInt() || complete.base.isPresent()) {
            throw new IllegalArgumentException("checkpoint " + complete.ordinal + " is not the base of " + ordinal);
        }
        Map<Long, StatePart> parts = new HashMap<>();
        complete.state.forEach(part -> parts.put(part.key(), part));
        List<StatePart> resolved = new ArrayList<>(state.size());
        for (StatePart part : state) {
            StatePart found = part.unchanged() ? parts.get(part.key()) : part;
            if (found == null) {
                throw new IllegalArgumentException("the base of checkpoint " + ordinal + " lacks the part " + part.key());
            }
            resolved.add(found);
        }
        return new ReplayCheckpoint(ordinal, resolved, window);
    }

    /** The packets this checkpoint holds itself, in the order they are applied. All of them when it has no base. */
    public List<RawPacketFrame> frames() {
        List<RawPacketFrame> frames = new ArrayList<>();
        state.forEach(part -> frames.addAll(part.frames()));
        frames.addAll(window);
        return frames;
    }
}
