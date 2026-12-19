package dev.voldechse.replayframework.format.internal;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Wire primitives of the binary artifacts: unsigned VarInts and VarLongs in
 * their canonical (shortest) encoding, zigzag numbers, raw bytes and strict
 * UTF-8 strings.
 *
 * <p>Readers fail with {@link CorruptReplayArtifactException} on truncated,
 * overlong, non-canonical or overflowing values and name the field in the
 * message. Not API: the package is internal to the replay format.</p>
 */
public final class Wire {

    private Wire() {
    }

    /** Returns the encoded size of an unsigned VarInt. */
    public static int sizeOfVarInt(int value) {
        requireUnsigned(value, "VarInt");
        int size = 1;
        while ((value & ~0x7F) != 0) {
            value >>>= 7;
            size++;
        }
        return size;
    }

    /** Returns the encoded size of an unsigned VarLong. */
    public static int sizeOfVarLong(long value) {
        requireUnsigned(value, "VarLong");
        int size = 1;
        while ((value & ~0x7FL) != 0) {
            value >>>= 7;
            size++;
        }
        return size;
    }

    /** Writes an unsigned VarInt. */
    public static void writeVarInt(OutputStream output, int value) throws IOException {
        requireUnsigned(value, "VarInt");
        while ((value & ~0x7F) != 0) {
            output.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        output.write(value);
    }

    /** Writes an unsigned VarLong. */
    public static void writeVarLong(OutputStream output, long value) throws IOException {
        requireUnsigned(value, "VarLong");
        while ((value & ~0x7FL) != 0) {
            output.write((int) ((value & 0x7F) | 0x80));
            value >>>= 7;
        }
        output.write((int) value);
    }

    /** Writes a length-prefixed, strictly encoded UTF-8 string. */
    public static void writeString(OutputStream output, String value) throws IOException {
        byte[] bytes = utf8(value);
        writeVarInt(output, bytes.length);
        output.write(bytes);
    }

    /**
     * Reads an unsigned VarInt.
     *
     * @param field name of the field for error messages
     */
    public static int readVarInt(InputStream input, String field)
            throws IOException, CorruptReplayArtifactException {
        long value = 0L;
        for (int index = 0; index < 5; index++) {
            int next = input.read();
            if (next < 0) {
                throw corrupt("truncated " + field);
            }
            value |= (long) (next & 0x7F) << (index * 7);
            if ((next & 0x80) == 0) {
                if (value > Integer.MAX_VALUE) {
                    throw corrupt("overflow in " + field);
                }
                if (sizeOfVarInt((int) value) != index + 1) {
                    throw corrupt("non-canonical encoding of " + field);
                }
                return (int) value;
            }
        }
        throw corrupt("overlong encoding of " + field);
    }

    /**
     * Reads an unsigned VarLong.
     *
     * @param field name of the field for error messages
     */
    public static long readVarLong(InputStream input, String field)
            throws IOException, CorruptReplayArtifactException {
        long value = 0L;
        for (int index = 0; index < 10; index++) {
            int next = input.read();
            if (next < 0) {
                throw corrupt("truncated " + field);
            }
            value |= (long) (next & 0x7F) << (index * 7);
            if ((next & 0x80) == 0) {
                if (value < 0L) {
                    throw corrupt("overflow in " + field);
                }
                if (sizeOfVarLong(value) != index + 1) {
                    throw corrupt("non-canonical encoding of " + field);
                }
                return value;
            }
        }
        throw corrupt("overlong encoding of " + field);
    }

    /** Reads exactly {@code length} bytes. */
    public static byte[] readBytes(InputStream input, int length, String field)
            throws IOException, CorruptReplayArtifactException {
        if (length < 0) {
            throw corrupt("negative length for " + field);
        }
        byte[] result = input.readNBytes(length);
        if (result.length != length) {
            throw corrupt("truncated " + field);
        }
        return result;
    }

    /**
     * Reads a length-prefixed UTF-8 string of 1 to {@code maxBytes} bytes.
     */
    public static String readString(InputStream input, int maxBytes, String field)
            throws IOException, CorruptReplayArtifactException {
        int length = readVarInt(input, field + " length");
        if (length == 0 || length > maxBytes) {
            throw corrupt(field + " length is outside 1 to " + maxBytes + " bytes");
        }
        byte[] bytes = readBytes(input, length, field);
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException exception) {
            throw corrupt(field + " is not valid UTF-8", exception);
        }
    }

    /**
     * Encodes a string as strict UTF-8.
     *
     * @throws IllegalArgumentException for malformed UTF-16 input
     */
    public static byte[] utf8(String value) {
        Objects.requireNonNull(value, "value");
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(value));
            byte[] bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            return bytes;
        } catch (CharacterCodingException exception) {
            throw new IllegalArgumentException("string is not valid UTF-16", exception);
        }
    }

    /** Maps a signed value to an unsigned one, small magnitudes first. */
    public static long zigzag(long value) {
        return (value << 1) ^ (value >> 63);
    }

    /** Reverses {@link #zigzag(long)}. */
    public static long unzigzag(long value) {
        return (value >>> 1) ^ -(value & 1L);
    }

    private static void requireUnsigned(long value, String type) {
        if (value < 0) {
            throw new IllegalArgumentException("unsigned " + type + " value must not be negative");
        }
    }

    static CorruptReplayArtifactException corrupt(String message) {
        return new CorruptReplayArtifactException(message);
    }

    static CorruptReplayArtifactException corrupt(String message, Throwable cause) {
        return new CorruptReplayArtifactException(message, cause);
    }
}
