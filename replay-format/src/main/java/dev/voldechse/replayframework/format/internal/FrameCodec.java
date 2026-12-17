package dev.voldechse.replayframework.format.internal;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;

/**
 * Frame records of segment and checkpoint bodies.
 *
 * <p>A body is a sequence of frame records of one track. A record holds:</p>
 * <ol>
 *     <li>record length (VarInt),</li>
 *     <li>elapsed time since the previous frame of the body (VarLong),</li>
 *     <li>server tick change since the previous frame (zigzag VarLong),</li>
 *     <li>sequence within the server tick (VarInt),</li>
 *     <li>source (VarInt): the framework or a contribution of the manifest,</li>
 *     <li>packet ID (VarInt),</li>
 *     <li>payload length (VarInt) and payload.</li>
 * </ol>
 *
 * <p>The first frame of a body is relative to zero. Phase and world are not
 * stored: every frame is a {@link PacketPhase#PLAY} packet, and its world is
 * the world of its track. A body is therefore only decoded from its start,
 * with an {@link Encoder} and a {@link Decoder} that carry the previous
 * frame.</p>
 *
 * <p>Not API: the package is internal to the replay format.</p>
 */
public final class FrameCodec {

    /** Largest payload of one frame. */
    public static final int MAX_PAYLOAD_LENGTH = 16 * 1024 * 1024;

    private FrameCodec() {
    }

    /**
     * Whether a frame belongs before another one: by elapsed time, then
     * server tick, then sequence.
     */
    public static boolean precedes(RawPacketFrame frame, RawPacketFrame other) {
        if (frame.elapsedNanos() != other.elapsedNanos()) {
            return frame.elapsedNanos() < other.elapsedNanos();
        }
        if (frame.serverTick() != other.serverTick()) {
            return frame.serverTick() < other.serverTick();
        }
        return frame.sequence() < other.sequence();
    }

    /** Encodes the frames of one body in order. */
    public static final class Encoder {
        private final TrackDescriptor track;
        private long previousElapsedNanos;
        private long previousServerTick;

        /** Creates the encoder of one body of a track. */
        public Encoder(TrackDescriptor track) {
            this.track = Objects.requireNonNull(track, "track");
        }

        /**
         * Returns the encoded length of the next record, including its length
         * prefix, without accepting the frame.
         */
        public long encodedLength(RawPacketFrame frame) {
            validate(frame);
            int bodyLength = bodyLength(frame);
            return Wire.sizeOfVarInt(bodyLength) + (long) bodyLength;
        }

        /** Writes the next record and makes it the base of the following one. */
        public void write(OutputStream output, RawPacketFrame frame) throws IOException {
            Objects.requireNonNull(output, "output");
            validate(frame);
            PacketPayload payload = frame.payload();
            Wire.writeVarInt(output, bodyLength(frame));
            Wire.writeVarLong(output, frame.elapsedNanos() - previousElapsedNanos);
            Wire.writeVarLong(output, Wire.zigzag(frame.serverTick() - previousServerTick));
            Wire.writeVarInt(output, frame.sequence());
            Wire.writeVarInt(output, frame.source());
            Wire.writeVarInt(output, frame.packetId());
            Wire.writeVarInt(output, payload.length());
            payload.writeTo(output);
            previousElapsedNanos = frame.elapsedNanos();
            previousServerTick = frame.serverTick();
        }

        private void validate(RawPacketFrame frame) {
            Objects.requireNonNull(frame, "frame");
            if (frame.phase() != PacketPhase.PLAY) {
                throw new IllegalArgumentException("a track only holds PLAY frames");
            }
            if (!frame.world().equals(track.frameWorld())) {
                throw new IllegalArgumentException(
                        "frame world " + frame.world().orElse("-")
                                + " does not belong to track " + track.id());
            }
            if (frame.elapsedNanos() < previousElapsedNanos) {
                throw new IllegalArgumentException("frames must be ordered by elapsed time");
            }
            if (frame.payload().length() > MAX_PAYLOAD_LENGTH) {
                throw new IllegalArgumentException("frame payload exceeds maximum length");
            }
        }

        private int bodyLength(RawPacketFrame frame) {
            int payloadLength = frame.payload().length();
            long length = Wire.sizeOfVarLong(frame.elapsedNanos() - previousElapsedNanos)
                    + (long) Wire.sizeOfVarLong(Wire.zigzag(frame.serverTick() - previousServerTick))
                    + Wire.sizeOfVarInt(frame.sequence())
                    + Wire.sizeOfVarInt(frame.source())
                    + Wire.sizeOfVarInt(frame.packetId())
                    + Wire.sizeOfVarInt(payloadLength)
                    + payloadLength;
            if (length > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("frame record is too large");
            }
            return (int) length;
        }
    }

    /** Decodes the frames of one body in order. */
    public static final class Decoder {
        private final TrackDescriptor track;
        private long previousElapsedNanos;
        private long previousServerTick;

        /** Creates the decoder of one body of a track. */
        public Decoder(TrackDescriptor track) {
            this.track = Objects.requireNonNull(track, "track");
        }

        /** Reads the next record. */
        public RawPacketFrame read(InputStream input)
                throws IOException, CorruptReplayArtifactException {
            Objects.requireNonNull(input, "input");
            int recordLength = Wire.readVarInt(input, "frame record length");
            if (recordLength <= 0) {
                throw Wire.corrupt("frame record length must be positive");
            }
            Streams.Limited record = new Streams.Limited(input, recordLength);
            long elapsedDelta = Wire.readVarLong(record, "frame elapsed time");
            long tickDelta = Wire.unzigzag(Wire.readVarLong(record, "frame server tick"));
            int sequence = Wire.readVarInt(record, "frame sequence");
            int source = Wire.readVarInt(record, "frame source");
            int packetId = Wire.readVarInt(record, "frame packet id");
            int payloadLength = Wire.readVarInt(record, "frame payload length");
            if (payloadLength > MAX_PAYLOAD_LENGTH) {
                throw Wire.corrupt("frame payload exceeds maximum length");
            }
            if (payloadLength > record.remaining()) {
                throw Wire.corrupt("payload length exceeds its frame record");
            }
            PacketPayload payload = PacketPayload.owning(
                    Wire.readBytes(record, payloadLength, "frame payload"));
            if (record.remaining() != 0L) {
                throw Wire.corrupt("frame record contains trailing bytes");
            }
            long elapsedNanos;
            long serverTick;
            try {
                elapsedNanos = Math.addExact(previousElapsedNanos, elapsedDelta);
                serverTick = Math.addExact(previousServerTick, tickDelta);
            } catch (ArithmeticException exception) {
                throw Wire.corrupt("frame time or tick overflows", exception);
            }
            RawPacketFrame frame;
            try {
                frame = new RawPacketFrame(
                        elapsedNanos, serverTick, sequence, PacketPhase.PLAY,
                        packetId, payload, track.frameWorld(), source);
            } catch (IllegalArgumentException | NullPointerException exception) {
                throw Wire.corrupt("decoded frame values are invalid", exception);
            }
            previousElapsedNanos = elapsedNanos;
            previousServerTick = serverTick;
            return frame;
        }
    }
}
