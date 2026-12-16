package dev.voldechse.replayframework.format;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Objects;

/**
 * The body of one packet, immutable, so that every stage of a recording hands
 * on the same instance instead of copying the bytes.
 */
public final class PacketPayload {

    private final byte[] bytes;

    private PacketPayload(byte[] bytes) {
        this.bytes = bytes;
    }

    /** Returns a payload with a copy of these bytes. */
    public static PacketPayload copyOf(byte[] bytes) {
        return new PacketPayload(Objects.requireNonNull(bytes, "bytes").clone());
    }

    /**
     * Returns a payload that takes over this array without copying it. For the
     * code that has just filled the array from a buffer: it must not keep or
     * change the array afterwards.
     */
    public static PacketPayload owning(byte[] bytes) {
        return new PacketPayload(Objects.requireNonNull(bytes, "bytes"));
    }

    /** The length in bytes. */
    public int length() {
        return bytes.length;
    }

    /** A read-only view of the bytes. */
    public ByteBuffer asReadOnlyBuffer() {
        return ByteBuffer.wrap(bytes).asReadOnlyBuffer();
    }

    /** Writes the bytes to a stream. */
    public void writeTo(OutputStream output) throws IOException {
        output.write(bytes);
    }

    /** Returns a copy of the bytes, for code that parses them. */
    public byte[] toByteArray() {
        return bytes.clone();
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof PacketPayload that && Arrays.equals(bytes, that.bytes);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(bytes);
    }

    @Override
    public String toString() {
        return "PacketPayload[length=" + bytes.length + "]";
    }
}
