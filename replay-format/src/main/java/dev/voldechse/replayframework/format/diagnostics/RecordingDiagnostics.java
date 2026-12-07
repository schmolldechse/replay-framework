package dev.voldechse.replayframework.format.diagnostics;

import dev.voldechse.replayframework.api.document.codec.reflect.DocumentNullable;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The content of {@code diagnostics.json}: how a replay was recorded, what
 * it contains per track and segment, and the server load while it was
 * recorded. See {@code docs/diagnostics.md}.
 *
 * <p>The file belongs to the optional feature
 * {@link dev.voldechse.replayframework.format.ReplayFeatures#DIAGNOSTICS}.
 * Values that were not set or not measured are {@code null}. Readers ignore
 * fields they do not know; {@link #schema()} changes only when the meaning
 * of an existing field changes.</p>
 *
 * @param schema schema version of this file
 * @param environment the software that recorded the replay
 * @param limits the recording limits in effect
 * @param packets the clientbound play packets of the adapter's registry
 * @param tracks statistics per track, ordered by track ID
 * @param health how close the recording came to its limits, and what it left out
 * @param timeline fixed windows of recording time
 */
public record RecordingDiagnostics(
        int schema,
        @DocumentNullable Environment environment,
        @DocumentNullable Limits limits,
        List<PacketType> packets,
        List<TrackStatistics> tracks,
        @DocumentNullable Health health,
        List<Window> timeline) {

    /** The schema this framework writes. */
    public static final int SCHEMA = 1;

    /** The path of the file in a replay. */
    public static final String PATH = "diagnostics.json";

    /** The label of an entity track whose entity carries its own name. */
    public static final String UNNAMED_ENTITY = "Entity";

    private static final Pattern ENTITY_TYPE = Pattern.compile("minecraft:[a-z0-9_./-]+");

    /** Validates the sections and copies the lists. */
    public RecordingDiagnostics {
        if (schema < 1) {
            throw new IllegalArgumentException("schema must be positive");
        }
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(limits, "limits");
        packets = copy(packets);
        tracks = copy(tracks);
        Objects.requireNonNull(health, "health");
        timeline = copy(timeline);
    }

    /**
     * The label diagnostics keep for a track. Labels of worlds and players
     * stay, since they are what a finding is looked up by. An entity track is
     * labelled with the entity's type, or with its custom name: that name is
     * text a player wrote, so it becomes {@link #UNNAMED_ENTITY}.
     *
     * @param track a track
     * @return the label to write
     */
    public static String trackLabel(TrackDescriptor track) {
        boolean entity = track.subject()
                .map(subject -> subject.kind() == TrackSubject.Kind.ENTITY)
                .orElse(false);
        return entity && !ENTITY_TYPE.matcher(track.label()).matches() ? UNNAMED_ENTITY : track.label();
    }

    /**
     * The software that recorded the replay.
     *
     * @param framework framework version
     * @param adapterId adapter ID
     * @param protocolVersion Minecraft protocol version
     * @param registryFingerprint packet registry fingerprint
     * @param payloadVersion adapter payload version
     * @param minecraftVersion Minecraft version of the server
     * @param server server software and build
     * @param java Java vendor and version
     * @param os operating system and architecture
     */
    public record Environment(
            @DocumentNullable String framework,
            @DocumentNullable String adapterId,
            int protocolVersion,
            @DocumentNullable String registryFingerprint,
            int payloadVersion,
            @DocumentNullable String minecraftVersion,
            @DocumentNullable String server,
            @DocumentNullable String java,
            @DocumentNullable String os) {
    }

    /**
     * The recording limits in effect; {@code null} when a limit was not set.
     *
     * @param maxSegmentBytes uncompressed bytes after which a segment rotates
     * @param maxSegmentDurationNanos duration after which a segment rotates
     * @param maxDurationNanos recording duration limit
     * @param maxTotalBytes payload byte limit
     * @param maxPackets packet limit
     * @param maxSegments segment limit
     * @param maxQueueBytes capture queue limit
     * @param checkpointIntervalNanos interval between checkpoints
     */
    public record Limits(
            long maxSegmentBytes,
            @DocumentNullable Long maxSegmentDurationNanos,
            @DocumentNullable Long maxDurationNanos,
            @DocumentNullable Long maxTotalBytes,
            @DocumentNullable Long maxPackets,
            @DocumentNullable Long maxSegments,
            @DocumentNullable Long maxQueueBytes,
            long checkpointIntervalNanos) {
    }

    /**
     * One packet type of the adapter's registry.
     *
     * @param id packet ID
     * @param name stable type name, such as {@code set_entity_motion}
     * @param disposition capture classification
     */
    public record PacketType(int id, @DocumentNullable String name, @DocumentNullable String disposition) {
    }

    /**
     * Statistics of one track.
     *
     * @param id track ID
     * @param kind track kind
     * @param label track label
     * @param frames frames written
     * @param payloadBytes payload bytes written
     * @param peakFramesPerTick most frames in one server tick
     * @param checkpoints checkpoints written
     * @param segments statistics per segment, in order
     * @param topPackets the packet types with the most frames, most first
     */
    public record TrackStatistics(
            int id,
            @DocumentNullable String kind,
            @DocumentNullable String label,
            long frames,
            long payloadBytes,
            int peakFramesPerTick,
            int checkpoints,
            List<SegmentStatistics> segments,
            List<PacketCount> topPackets) {

        /** Copies the lists. */
        public TrackStatistics {
            segments = copy(segments);
            topPackets = copy(topPackets);
        }
    }

    /**
     * Statistics of one segment.
     *
     * @param ordinal segment number within its track
     * @param startNanos recording time of the first frame
     * @param endNanos recording time of the last frame
     * @param frames frames in the segment
     * @param payloadBytes payload bytes in the segment
     * @param storedBytes size of the compressed segment file
     * @param ticks server ticks with at least one frame
     * @param peakFramesPerTick most frames in one server tick
     */
    public record SegmentStatistics(
            int ordinal,
            long startNanos,
            long endNanos,
            long frames,
            long payloadBytes,
            long storedBytes,
            long ticks,
            int peakFramesPerTick) {
    }

    /**
     * Frames and bytes of one packet type.
     *
     * @param packetId packet ID, as in {@link PacketType#id()}
     * @param frames frames of this type
     * @param payloadBytes payload bytes of this type
     */
    public record PacketCount(int packetId, long frames, long payloadBytes) {
    }

    /**
     * How close the recording came to its limits, and what it left out.
     *
     * @param queuePeakBytes most bytes waiting in the capture queue at once
     * @param queueLimitBytes the capture queue limit, when set
     * @param outOfScope packets outside the recording's scope
     * @param recipientCopiesMerged copies of one packet sent to several players, merged into one frame
     */
    public record Health(
            long queuePeakBytes,
            @DocumentNullable Long queueLimitBytes,
            long outOfScope,
            long recipientCopiesMerged) {
    }

    /**
     * One window of recording time.
     *
     * @param startNanos recording time at which the window starts
     * @param endNanos recording time at which the window ends
     * @param frames frames written in the window, over all tracks
     * @param payloadBytes payload bytes written in the window
     * @param ticks server ticks measured in the window
     * @param msptMin shortest tick in milliseconds
     * @param msptMedian median tick in milliseconds
     * @param msptP95 95th percentile tick in milliseconds
     * @param msptMax longest tick in milliseconds
     * @param entities entities on the server at the end of the window
     * @param chunks loaded chunks at the end of the window
     * @param players online players at the end of the window
     */
    public record Window(
            long startNanos,
            long endNanos,
            long frames,
            long payloadBytes,
            int ticks,
            @DocumentNullable Double msptMin,
            @DocumentNullable Double msptMedian,
            @DocumentNullable Double msptP95,
            @DocumentNullable Double msptMax,
            @DocumentNullable Integer entities,
            @DocumentNullable Integer chunks,
            @DocumentNullable Integer players) {
    }

    private static <T> List<T> copy(List<T> values) {
        return values == null ? List.of() : List.copyOf(values);
    }
}
