package dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint;

/**
 * How a checkpoint-relevant packet contributes to a checkpoint.
 *
 * <p>{@link #SNAPSHOT} packets are reconstructed by a generator of the
 * version's snapshot source. {@link #DELTA_ONLY} packets keep their place in
 * the delta stream during seek reconstruction but are not written into a
 * checkpoint themselves.</p>
 */
public enum CheckpointRestore {

    /** A snapshot generator writes this state into every checkpoint. */
    SNAPSHOT,

    /** The packet is applied from the deltas after a checkpoint, never inside one. */
    DELTA_ONLY
}
