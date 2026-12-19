package dev.voldechse.replayframework.api.diagnostics.inspect;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What an inspection can query.
 *
 * @param replayId the inspected replay
 * @param durationNanos recording duration
 * @param tracks the tracks, ordered by ID
 * @param packetTypes packet types known by name, ordered by ID
 * @param decodingUnavailable why this server shows packets without their
 *                            fields; empty when it decodes them
 */
public record InspectionOverview(
        ReplayId replayId,
        long durationNanos,
        List<InspectedTrack> tracks,
        List<PacketType> packetTypes,
        Optional<String> decodingUnavailable) {

    /** Copies the lists. */
    public InspectionOverview {
        Objects.requireNonNull(replayId, "replayId");
        tracks = List.copyOf(tracks);
        packetTypes = List.copyOf(packetTypes);
        Objects.requireNonNull(decodingUnavailable, "decodingUnavailable");
    }

    /**
     * A track of the replay.
     *
     * @param id track ID
     * @param kind {@code GLOBAL}, {@code WORLD}, {@code STATE} or {@code BLOCK_STATE}
     * @param world world of the track's frames, when it has one
     * @param label display name, for example a player's name; may be empty
     * @param segments number of segments
     */
    public record InspectedTrack(int id, String kind, Optional<String> world, String label, int segments) {
    }

    /**
     * A packet type.
     *
     * @param id numeric packet ID of the recording's protocol
     * @param name packet name, for example {@code minecraft:set_entity_motion}
     */
    public record PacketType(int id, String name) {
    }
}
