package dev.voldechse.replayframework.core.recording.track;

import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Decides what of a track's state a checkpoint holds itself. A large state is
 * mostly the same from one barrier to the next, so its checkpoint names the
 * last complete one as its base and holds only what differs from it.
 *
 * <p>A seek reads a checkpoint and its base, which is never more than one:
 * once the changes make up a quarter of the state, the checkpoint is complete
 * and becomes the base of those that follow.</p>
 *
 * <p>Owned by the track's writer.</p>
 */
final class CheckpointBase {

    /** Below this a base would cost a second read and save next to nothing. */
    static final long SMALL_STATE_BYTES = 64L * 1024L;
    /** The changes may be at most this part of the state. */
    private static final int CHANGED_SHARE = 4;

    private int ordinal = -1;
    /** What the parts of the base were, by key; a digest, because the parts themselves are megabytes. */
    private Map<Long, ByteBuffer> parts = Map.of();

    /** The checkpoint to store for a complete state. */
    ReplayCheckpoint checkpoint(int next, List<StatePart> state, List<RawPacketFrame> window) {
        long bytes = state.stream().mapToLong(CheckpointBase::bytes).sum();
        if (bytes < SMALL_STATE_BYTES) {
            return new ReplayCheckpoint(next, state, window);
        }
        Map<Long, ByteBuffer> digests = new HashMap<>();
        List<StatePart> stored = new ArrayList<>(state.size());
        long changed = 0L;
        for (StatePart part : state) {
            ByteBuffer digest = digest(part);
            digests.put(part.key(), digest);
            if (digest.equals(parts.get(part.key()))) {
                stored.add(new StatePart(part.key(), List.of()));
            } else {
                stored.add(part);
                changed += bytes(part);
            }
        }
        if (ordinal < 0 || changed > bytes / CHANGED_SHARE) {
            ordinal = next;
            parts = digests;
            return new ReplayCheckpoint(next, state, window);
        }
        return new ReplayCheckpoint(next, OptionalInt.of(ordinal), stored, window);
    }

    private static long bytes(StatePart part) {
        return part.frames().stream().mapToLong(frame -> frame.payload().length()).sum();
    }

    private static ByteBuffer digest(StatePart part) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("every Java platform has SHA-256", impossible);
        }
        ByteBuffer header = ByteBuffer.allocate(2 * Integer.BYTES);
        for (RawPacketFrame frame : part.frames()) {
            digest.update(header.clear().putInt(frame.packetId()).putInt(frame.payload().length()).flip());
            digest.update(frame.payload().asReadOnlyBuffer());
        }
        return ByteBuffer.wrap(digest.digest());
    }
}
