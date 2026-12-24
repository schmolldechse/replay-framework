package dev.voldechse.replayframework.adapter.paper.state;

/**
 * Combines the parts of a state into one value that changes with the state.
 *
 * <p>Every part passes through the finalizer of SplitMix64 together with the parts before it. A sum
 * of weighted parts is not enough: a shot takes an arrow and damages the bow in the same tick, and
 * with the weight 31 the two changes can cancel each other out.</p>
 */
public final class Signature {

    /** The signature of a state without parts. */
    public static final long EMPTY = 0L;

    private Signature() {
    }

    /** The signature with one more part. The order of the parts matters. */
    public static long with(long signature, long part) {
        long mixed = signature + part + 0x9E3779B97F4A7C15L;
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        return mixed ^ (mixed >>> 31);
    }
}
