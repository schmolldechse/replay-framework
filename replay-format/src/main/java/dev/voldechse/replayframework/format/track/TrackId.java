package dev.voldechse.replayframework.format.track;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.Codecs;

/**
 * Small, replay-unique identifier of one track; also the directory name of
 * its artifacts. Track IDs are assigned in creation order.
 *
 * @param value the non-negative ID
 */
public record TrackId(int value) {

    /** How an identifier is written: as its number. */
    public static final Codec<TrackId> CODEC = Codecs.INT.xmap(TrackId::new, TrackId::value);

    /** Validates the identifier range. */
    public TrackId {
        if (value < 0) {
            throw new IllegalArgumentException("track id must not be negative");
        }
    }

    /** The directory of the track's files, relative to the replay root. */
    public String directory() {
        return "tracks/" + value;
    }
}
