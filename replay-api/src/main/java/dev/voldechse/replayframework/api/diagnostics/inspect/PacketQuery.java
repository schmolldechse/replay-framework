package dev.voldechse.replayframework.api.diagnostics.inspect;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Which packets of one track to list.
 *
 * @param track track ID
 * @param fromNanos recording time of the first packet, inclusive
 * @param toNanos recording time after the last packet, exclusive
 * @param packetIds packet types to list; empty lists every type
 * @param resumeAt the next position of the previous page; empty for the first page
 * @param limit most packets of a page, up to {@value #MAX_LIMIT}
 */
public record PacketQuery(
        int track,
        long fromNanos,
        long toNanos,
        Set<Integer> packetIds,
        Optional<PacketRef> resumeAt,
        int limit) {

    /** Most packets one page holds. */
    public static final int MAX_LIMIT = 500;

    /** Validates the range and that the position belongs to the track. */
    public PacketQuery {
        if (track < 0 || fromNanos < 0 || toNanos < fromNanos) {
            throw new IllegalArgumentException("invalid track or time range");
        }
        packetIds = Set.copyOf(packetIds);
        Objects.requireNonNull(resumeAt, "resumeAt");
        if (resumeAt.isPresent() && resumeAt.get().track() != track) {
            throw new IllegalArgumentException("resumeAt belongs to another track");
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must lie between 1 and " + MAX_LIMIT);
        }
    }

    /**
     * The first page of every packet of a track.
     *
     * @param track track ID
     * @return the query
     */
    public static PacketQuery all(int track) {
        return new PacketQuery(track, 0L, Long.MAX_VALUE, Set.of(), Optional.empty(), 100);
    }
}
