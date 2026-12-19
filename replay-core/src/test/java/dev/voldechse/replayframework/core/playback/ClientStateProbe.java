package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.StubPlaybackBridge;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Test playback bridge that folds delivered frames into a small semantic model
 * and hashes it.
 *
 * <p>The model covers entity presence, position and name. It is the seed of the
 * reusable state-hash harness: case 022 can extend the frame set and the model
 * with checkpoint content such as metadata, effects, bossbars and tab list
 * entries without changing the path-independence assertions.</p>
 */
final class ClientStateProbe extends StubPlaybackBridge {

    static final int SPAWN = 1;
    static final int MOVE = 2;
    static final int REMOVE = 3;
    static final int RENAME = 4;

    private final Map<Integer, Long> positions = new TreeMap<>();
    private final Map<Integer, String> names = new TreeMap<>();
    private final Set<Integer> present = new TreeSet<>();

    @Override
    protected void deliver(java.util.List<RawPacketFrame> frames,
            dev.voldechse.replayframework.adapter.PlaybackEmissionMode mode) {
        for (RawPacketFrame frame : frames) {
            send(frame);
        }
    }

    void send(RawPacketFrame frame) {
        ByteBuffer buffer = ByteBuffer.wrap(frame.payload().toByteArray());
        switch (frame.packetId()) {
            case SPAWN -> {
                int entityId = buffer.getInt();
                long position = buffer.getLong();
                String name = readString(buffer);
                present.add(entityId);
                positions.put(entityId, position);
                names.put(entityId, name);
            }
            case MOVE -> {
                int entityId = buffer.getInt();
                long delta = buffer.getLong();
                if (present.contains(entityId)) {
                    positions.merge(entityId, delta, Long::sum);
                }
            }
            case REMOVE -> {
                int entityId = buffer.getInt();
                present.remove(entityId);
                positions.remove(entityId);
                names.remove(entityId);
            }
            case RENAME -> {
                int entityId = buffer.getInt();
                names.put(entityId, readString(buffer));
            }
            default -> throw new IllegalArgumentException("unknown test packet " + frame.packetId());
        }
    }

    @Override
    protected void resetView() {
        positions.clear();
        names.clear();
        present.clear();
    }

    String stateHash() {
        StringBuilder canonical = new StringBuilder();
        for (int entityId : present) {
            canonical.append(entityId)
                    .append(':')
                    .append(positions.get(entityId))
                    .append(':')
                    .append(names.get(entityId))
                    .append('\n');
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is not available", failure);
        }
    }

    static RawPacketFrame spawn(
            long elapsedNanos, long serverTick, int sequence, int entityId, long position, String name) {
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        ByteBuffer buffer = ByteBuffer.allocate(4 + 8 + 4 + nameBytes.length);
        buffer.putInt(entityId).putLong(position).putInt(nameBytes.length).put(nameBytes);
        return frame(elapsedNanos, serverTick, sequence, SPAWN, buffer.array());
    }

    static RawPacketFrame move(
            long elapsedNanos, long serverTick, int sequence, int entityId, long delta) {
        ByteBuffer buffer = ByteBuffer.allocate(4 + 8);
        buffer.putInt(entityId).putLong(delta);
        return frame(elapsedNanos, serverTick, sequence, MOVE, buffer.array());
    }

    static RawPacketFrame remove(
            long elapsedNanos, long serverTick, int sequence, int entityId) {
        ByteBuffer buffer = ByteBuffer.allocate(4);
        buffer.putInt(entityId);
        return frame(elapsedNanos, serverTick, sequence, REMOVE, buffer.array());
    }

    static RawPacketFrame rename(
            long elapsedNanos, long serverTick, int sequence, int entityId, String name) {
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        ByteBuffer buffer = ByteBuffer.allocate(4 + 4 + nameBytes.length);
        buffer.putInt(entityId).putInt(nameBytes.length).put(nameBytes);
        return frame(elapsedNanos, serverTick, sequence, RENAME, buffer.array());
    }

    static RawPacketFrame frame(
            long elapsedNanos, long serverTick, int sequence, int packetId, byte[] payload) {
        return new RawPacketFrame(
                elapsedNanos, serverTick, sequence, PacketPhase.PLAY, packetId, PacketPayload.copyOf(payload));
    }

    private static String readString(ByteBuffer buffer) {
        int length = buffer.getInt();
        byte[] bytes = new byte[length];
        buffer.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
