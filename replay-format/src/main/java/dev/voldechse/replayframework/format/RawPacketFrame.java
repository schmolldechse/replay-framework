package dev.voldechse.replayframework.format;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable raw clientbound packet frame.
 *
 * @param elapsedNanos elapsed recording time in nanoseconds
 * @param serverTick server tick at capture time
 * @param sequence sequence within the server tick
 * @param phase protocol phase
 * @param packetId adapter-specific clientbound packet id
 * @param payload packet payload before transport compression and encryption
 * @param world namespaced key of the world the packet belongs to; empty for
 *              packets that belong to no world, such as chat or the tab list.
 *              A recording can span several worlds, and a client can only
 *              apply the packets of the world it is in. The world is not
 *              stored per frame: it is the world of the frame's track.
 * @param source who the packet comes from: {@link #FRAMEWORK}, or the ID of a
 *               contribution the manifest lists
 */
public record RawPacketFrame(
        long elapsedNanos,
        long serverTick,
        int sequence,
        PacketPhase phase,
        int packetId,
        PacketPayload payload,
        Optional<String> world,
        int source) {

    /** The packet ID of a frame with one value of a contribution's own data. */
    public static final int DATA_VALUE = Integer.MAX_VALUE - 1;

    /** The packet ID of a frame with the whole state of a contribution's own data. */
    public static final int DATA_STATE = Integer.MAX_VALUE;

    /** Whether the frame holds a plugin's own data instead of a packet. */
    public boolean data() {
        return packetId >= DATA_VALUE;
    }

    /** The source of a packet the framework captured itself. */
    public static final int FRAMEWORK = 0;

    /** Longest world key in UTF-8 bytes. */
    public static final int MAX_WORLD_LENGTH = 256;

    /** Creates a frame that belongs to no world. */
    public RawPacketFrame(
            long elapsedNanos,
            long serverTick,
            int sequence,
            PacketPhase phase,
            int packetId,
            PacketPayload payload) {
        this(elapsedNanos, serverTick, sequence, phase, packetId, payload, Optional.empty(), FRAMEWORK);
    }

    /** Creates a frame of the framework. */
    public RawPacketFrame(
            long elapsedNanos,
            long serverTick,
            int sequence,
            PacketPhase phase,
            int packetId,
            PacketPayload payload,
            Optional<String> world) {
        this(elapsedNanos, serverTick, sequence, phase, packetId, payload, world, FRAMEWORK);
    }

    public RawPacketFrame {
        if (elapsedNanos < 0) {
            throw new IllegalArgumentException("elapsedNanos must not be negative");
        }
        if (serverTick < 0) {
            throw new IllegalArgumentException("serverTick must not be negative");
        }
        if (sequence < 0) {
            throw new IllegalArgumentException("sequence must not be negative");
        }
        Objects.requireNonNull(phase, "phase");
        if (packetId < 0) {
            throw new IllegalArgumentException("packetId must not be negative");
        }
        Objects.requireNonNull(payload, "payload");
        if (source < 0) {
            throw new IllegalArgumentException("source must not be negative");
        }
        Objects.requireNonNull(world, "world");
        world.ifPresent(RawPacketFrame::requireWorldKey);
    }

    /**
     * Validates a world key.
     *
     * @param key world key
     * @return the key
     * @throws IllegalArgumentException when it is blank or too long
     */
    public static String requireWorldKey(String key) {
        Objects.requireNonNull(key, "world");
        if (key.isBlank()) {
            throw new IllegalArgumentException("world must not be blank");
        }
        if (key.getBytes(StandardCharsets.UTF_8).length > MAX_WORLD_LENGTH) {
            throw new IllegalArgumentException("world key is too long");
        }
        return key;
    }

    /** Whether a client in the given world applies this frame. */
    public boolean appliesTo(String viewedWorld) {
        Objects.requireNonNull(viewedWorld, "viewedWorld");
        return world.isEmpty() || world.get().equals(viewedWorld);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof RawPacketFrame that)) {
            return false;
        }
        return elapsedNanos == that.elapsedNanos
                && serverTick == that.serverTick
                && sequence == that.sequence
                && phase == that.phase
                && packetId == that.packetId
                && source == that.source
                && world.equals(that.world)
                && payload.equals(that.payload);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(elapsedNanos, serverTick, sequence, phase, packetId, world, source);
        return 31 * result + payload.hashCode();
    }

    @Override
    public String toString() {
        return "RawPacketFrame[elapsedNanos=" + elapsedNanos
                + ", serverTick=" + serverTick
                + ", sequence=" + sequence
                + ", phase=" + phase
                + ", packetId=" + packetId
                + ", world=" + world.orElse("-")
                + ", source=" + source
                + ", payloadLength=" + payload.length()
                + "]";
    }
}
