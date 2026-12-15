package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.api.document.codec.reflect.DocumentNullable;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import java.util.List;

/**
 * Everything the analysis knows about a stored replay: the input of the
 * viewer, as {@code report.json}.
 *
 * <p>Like {@code diagnostics.json}, the schema only grows: new fields are
 * added and none changes its meaning, so a viewer reads older reports.
 * Times are nanoseconds of recording time, sizes are bytes.</p>
 *
 * @param schema report schema, {@link #SCHEMA}
 * @param generator what produced the report, with its version
 * @param replay identity and size of the replay
 * @param requirements what playing the replay needs
 * @param recording the recording diagnostics; {@code null} without them
 * @param bucketNanos length of a density bucket
 * @param tracks per track: segments, packet types and density
 * @param verification the integrity check
 */
public record ReplayReport(
        int schema,
        @DocumentNullable String generator,
        @DocumentNullable Replay replay,
        @DocumentNullable Requirements requirements,
        @DocumentNullable RecordingDiagnostics recording,
        long bucketNanos,
        List<TrackReport> tracks,
        @DocumentNullable Verification verification) {

    /** The report schema this framework writes. */
    public static final int SCHEMA = 1;

    /** Copies the lists. */
    public ReplayReport {
        tracks = List.copyOf(tracks);
    }

    /**
     * Identity and size of the replay.
     *
     * @param replayId replay ID
     * @param format container format version
     * @param durationNanos duration
     * @param requiredFeatures features a reader must know
     * @param optionalFeatures features a reader may ignore
     * @param files files in the manifest
     * @param storedBytes stored bytes of all files
     */
    public record Replay(
            @DocumentNullable String replayId,
            int format,
            long durationNanos,
            List<String> requiredFeatures,
            List<String> optionalFeatures,
            int files,
            long storedBytes) {
    }

    /**
     * What playing the replay needs. The analysis has no adapter, so it
     * names the adapter instead of checking it.
     *
     * @param formatReadable whether this framework reads the format version
     * @param unknownRequiredFeatures required features this framework does not know
     * @param adapterId adapter that recorded the replay
     * @param protocolVersion Minecraft protocol version
     * @param payloadVersion adapter payload version
     * @param registryFingerprint adapter registry fingerprint
     */
    public record Requirements(
            boolean formatReadable,
            List<String> unknownRequiredFeatures,
            @DocumentNullable String adapterId,
            int protocolVersion,
            int payloadVersion,
            @DocumentNullable String registryFingerprint) {
    }

    /**
     * One track, measured from its decoded frames.
     *
     * @param id track ID
     * @param kind track kind
     * @param label label of the track; a player's name for a player's state track,
     *              the entity type or a number for an entity's
     * @param world world of a world track; {@code null} otherwise
     * @param subjectKind {@code PLAYER} or {@code ENTITY} for a state track; {@code null} otherwise
     * @param checkpoints checkpoint files
     * @param storedBytes stored bytes of all its files
     * @param frames frames
     * @param payloadBytes payload bytes
     * @param ticks server ticks with frames
     * @param peakFramesPerTick most frames in one server tick
     * @param segments every segment
     * @param packets packet types by frames, most frequent first
     * @param density frames per bucket from recording time zero, up to its last frame
     */
    public record TrackReport(
            int id,
            @DocumentNullable String kind,
            @DocumentNullable String label,
            @DocumentNullable String world,
            @DocumentNullable String subjectKind,
            int checkpoints,
            long storedBytes,
            long frames,
            long payloadBytes,
            long ticks,
            int peakFramesPerTick,
            List<SegmentReport> segments,
            List<PacketCount> packets,
            List<Bucket> density) {

        /** Copies the lists. */
        public TrackReport {
            segments = List.copyOf(segments);
            packets = List.copyOf(packets);
            density = List.copyOf(density);
        }
    }

    /**
     * One segment, decoded and timed.
     *
     * @param ordinal segment ordinal
     * @param startNanos time of its first frame
     * @param endNanos time of its last frame
     * @param frames frames
     * @param payloadBytes payload bytes
     * @param storedBytes compressed size on disk
     * @param ticks server ticks with frames
     * @param peakFramesPerTick most frames in one server tick
     * @param decodeMicros time to read and decode it
     */
    public record SegmentReport(
            int ordinal,
            long startNanos,
            long endNanos,
            long frames,
            long payloadBytes,
            long storedBytes,
            long ticks,
            int peakFramesPerTick,
            long decodeMicros) {
    }

    /**
     * Frames and bytes of one packet type.
     *
     * @param packetId packet ID
     * @param name packet name, or {@code #id}
     * @param frames frames
     * @param payloadBytes payload bytes
     */
    public record PacketCount(int packetId, @DocumentNullable String name, long frames, long payloadBytes) {
    }

    /**
     * Frames in one density bucket.
     *
     * @param startNanos start of the bucket
     * @param frames frames
     * @param payloadBytes payload bytes
     * @param ticks server ticks with frames
     * @param peakFramesPerTick most frames in one server tick
     */
    public record Bucket(long startNanos, long frames, long payloadBytes, long ticks, int peakFramesPerTick) {
    }

    /**
     * The integrity check. The replay passes when no finding is an error.
     *
     * @param files files checked by size and SHA-256
     * @param segments segments decoded
     * @param checkpoints checkpoints decoded
     * @param anchors barrier anchors of the indexes checked
     * @param findings what is wrong or unusual
     */
    public record Verification(int files, int segments, int checkpoints, long anchors, List<Finding> findings) {

        /** Copies the findings. */
        public Verification {
            findings = List.copyOf(findings);
        }

        /**
         * Whether no finding is an error.
         *
         * @return {@code true} when the replay passed
         */
        public boolean passed() {
            return findings.stream().noneMatch(finding -> finding.severity() == Severity.ERROR);
        }
    }

    /**
     * One finding of the integrity check.
     *
     * @param severity how serious it is
     * @param path the file, relative to the replay
     * @param message what is wrong
     */
    public record Finding(
            @DocumentNullable Severity severity, @DocumentNullable String path, @DocumentNullable String message) {
    }

    /** How serious a finding is. */
    public enum Severity {
        /** The replay is damaged or inconsistent. */
        ERROR,
        /** Something a reader ignores, such as a file the manifest does not list. */
        WARNING
    }
}
