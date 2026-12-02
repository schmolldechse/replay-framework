package dev.voldechse.replayframework.api.diagnostics.inspect;

/**
 * The position of a packet in a replay.
 *
 * @param track track ID
 * @param segment segment ordinal
 * @param frame index of the frame in the segment
 */
public record PacketRef(int track, int segment, int frame) {

    /** Validates the position. */
    public PacketRef {
        if (track < 0 || segment < 0 || frame < 0) {
            throw new IllegalArgumentException("a packet position must not be negative");
        }
    }
}
