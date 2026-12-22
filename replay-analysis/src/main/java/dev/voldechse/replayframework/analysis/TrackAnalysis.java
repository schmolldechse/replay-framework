package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackType;
import dev.voldechse.replayframework.format.track.type.SubjectTrack;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * One pass over a track: the index first, so its seek points and segment
 * windows can be checked while each segment is decoded, then the segments,
 * then the checkpoints.
 */
final class TrackAnalysis {

    /** Counts over every track, for the verification summary. */
    static final class Totals {
        int segments;
        int checkpoints;
        long anchors;
    }

    private final ReplayDirectory replay;
    private final TrackSpec track;
    private final String label;
    private final PacketNames names;
    private final long bucketNanos;
    private final ReplayAnalyzer.Findings findings;
    private final Totals totals;

    private final Map<Integer, long[]> packets = new HashMap<>();
    private final TreeMap<Long, BucketState> buckets = new TreeMap<>();
    private final TickCounter trackTicks = new TickCounter();
    private final Set<Integer> reportedNonCapture = new HashSet<>();
    private long frames;
    private long payloadBytes;
    private int barriers = -1;

    TrackAnalysis(
            ReplayDirectory replay,
            TrackSpec track,
            String label,
            PacketNames names,
            long bucketNanos,
            ReplayAnalyzer.Findings findings,
            Totals totals) {
        this.replay = replay;
        this.track = track;
        this.label = label;
        this.names = names;
        this.bucketNanos = bucketNanos;
        this.findings = findings;
        this.totals = totals;
    }

    ReplayReport.TrackReport run() {
        List<ReplayDirectory.ArtifactRef> segmentRefs = replay.segments(track);
        List<ReplayDirectory.ArtifactRef> checkpointRefs = replay.checkpoints(track);
        checkOrdinals(segmentRefs, "segment");
        ReplayIndex index = readIndex(track.id().value(), segmentRefs.size(), checkpointRefs);

        List<ReplayReport.SegmentReport> segments = new ArrayList<>();
        long previousEnd = -1L;
        for (ReplayDirectory.ArtifactRef ref : segmentRefs) {
            totals.segments++;
            ReplaySegmentReader.DecodedSegment decoded;
            long started = System.nanoTime();
            try {
                decoded = new ReplaySegmentReader().read(replay.path(ref.file()));
            } catch (IOException exception) {
                findings.error(ref.file().path(), "cannot be read: " + exception.getMessage());
                continue;
            }
            long decodeMicros = (System.nanoTime() - started) / 1_000L;
            if (!decoded.header().adapterId().equals(replay.manifest().adapterId())) {
                findings.error(ref.file().path(), "was written by " + decoded.header().adapterId()
                        + ", the replay by " + replay.manifest().adapterId());
            }
            if (!decoded.frames().isEmpty()) {
                if (decoded.header().startElapsedNanos() < previousEnd) {
                    findings.error(ref.file().path(), "starts before the previous segment ends");
                }
                previousEnd = decoded.header().endElapsedNanos();
            }
            if (index != null) {
                checkWindow(ref, decoded, index);
                checkSeekPoints(ref, decoded, index);
            }
            segments.add(measure(ref, decoded, decodeMicros));
        }

        Map<Integer, Set<Long>> complete = new HashMap<>();
        for (ReplayDirectory.ArtifactRef ref : checkpointRefs) {
            totals.checkpoints++;
            checkCheckpoint(ref, complete);
        }

        return new ReplayReport.TrackReport(
                track.id().value(),
                track.type().id(),
                label,
                track.recordedWorld().orElse(null),
                subjectKind(track),
                checkpointRefs.size(),
                replay.manifest().files(track).stream().mapToLong(ReplayManifest.ArtifactFile::sizeBytes).sum(),
                frames,
                payloadBytes,
                trackTicks.ticks(),
                trackTicks.peak(),
                segments,
                packetCounts(),
                density());
    }

    /**
     * A checkpoint must belong to the barrier its name says, and a base must
     * be a complete checkpoint that has the parts taken from it.
     *
     * @param complete the parts of the complete checkpoints before it, by ordinal
     */
    private void checkCheckpoint(ReplayDirectory.ArtifactRef ref, Map<Integer, Set<Long>> complete) {
        ReplayCheckpoint checkpoint;
        try {
            checkpoint = new ReplayCheckpointReader().read(replay.path(ref.file()));
        } catch (IOException exception) {
            findings.error(ref.file().path(), "cannot be read: " + exception.getMessage());
            return;
        }
        if (checkpoint.ordinal() != ref.ordinal()) {
            findings.error(ref.file().path(),
                    "holds ordinal " + checkpoint.ordinal() + ", its name says " + ref.ordinal());
        }
        Set<Long> parts = new HashSet<>();
        Set<Long> named = new HashSet<>();
        for (StatePart part : checkpoint.state()) {
            (part.frames().isEmpty() ? named : parts).add(part.key());
        }
        if (checkpoint.base().isEmpty()) {
            complete.put(ref.ordinal(), parts);
        } else if (!complete.getOrDefault(checkpoint.base().getAsInt(), Set.of()).containsAll(named)) {
            findings.error(ref.file().path(),
                    "takes parts from checkpoint " + checkpoint.base().getAsInt() + ", which does not have them");
        }
    }

    private ReplayReport.SegmentReport measure(
            ReplayDirectory.ArtifactRef ref, ReplaySegmentReader.DecodedSegment decoded, long decodeMicros) {
        TickCounter ticks = new TickCounter();
        long bytes = 0L;
        for (RawPacketFrame frame : decoded.frames()) {
            int length = frame.payload().length();
            ticks.add(frame.serverTick());
            trackTicks.add(frame.serverTick());
            checkCaptureEligibility(frame.packetId(), ref.file().path());
            bytes += length;
            long[] counts = packets.computeIfAbsent(frame.packetId(), id -> new long[2]);
            counts[0]++;
            counts[1] += length;
            buckets.computeIfAbsent(frame.elapsedNanos() / bucketNanos, index -> new BucketState())
                    .add(frame.serverTick(), length);
        }
        frames += decoded.frames().size();
        payloadBytes += bytes;
        return new ReplayReport.SegmentReport(
                ref.ordinal(),
                decoded.header().startElapsedNanos(),
                decoded.header().endElapsedNanos(),
                decoded.frames().size(),
                bytes,
                ref.file().sizeBytes(),
                ticks.ticks(),
                ticks.peak(),
                decodeMicros);
    }

    /**
     * Reads the index and checks what does not need the segments: that it
     * names the segments of the track, and that it declares a checkpoint
     * exactly where the track has a checkpoint file.
     *
     * @return the index, or {@code null} when it cannot be read
     */
    private ReplayIndex readIndex(int trackId, int segmentCount, List<ReplayDirectory.ArtifactRef> checkpointRefs) {
        String path = replay.index(track).path();
        ReplayIndex index;
        try {
            index = new ReplayIndexReader().read(replay.path(replay.index(track)));
        } catch (IOException exception) {
            findings.error(path, "cannot be read: " + exception.getMessage());
            return null;
        }
        barriers = index.points().size();
        totals.anchors += barriers;
        if (index.segments().size() != segmentCount) {
            findings.error(path, "describes " + index.segments().size() + " segments, the track has " + segmentCount);
        }
        Set<Integer> files = new HashSet<>();
        for (ReplayDirectory.ArtifactRef ref : checkpointRefs) {
            files.add(ref.ordinal());
            if (ref.ordinal() >= barriers) {
                findings.error(ref.file().path(), "is checkpoint " + ref.ordinal()
                        + ", but the index has " + barriers + " barriers");
            }
        }
        for (int ordinal = 0; ordinal < barriers; ordinal++) {
            boolean stored = index.points().get(ordinal).checkpointStored();
            if (stored != files.contains(ordinal)) {
                findings.error(path, "barrier " + ordinal + " says its checkpoint is "
                        + (stored ? "stored" : "not stored") + ", which the checkpoint files contradict");
            }
        }
        if (replay.manifest().barriers().size() != barriers) {
            findings.error(path, "has seek points for " + barriers + " barriers, the manifest has "
                    + replay.manifest().barriers().size());
        }
        return index;
    }

    /** A segment must cover the time and frames its index window declares. */
    private void checkWindow(
            ReplayDirectory.ArtifactRef ref, ReplaySegmentReader.DecodedSegment decoded, ReplayIndex index) {
        if (ref.ordinal() >= index.segments().size()) {
            return;
        }
        SegmentWindow window = index.segments().get(ref.ordinal());
        if (window.startNanos() != decoded.header().startElapsedNanos()
                || window.endNanos() != decoded.header().endElapsedNanos()
                || window.frameCount() != decoded.header().frameCount()) {
            findings.error(replay.index(track).path(), "describes segment " + ref.ordinal()
                    + " differently from the segment's header");
        }
    }

    /** A seek point must start at a frame of its segment, or at its end. */
    private void checkSeekPoints(
            ReplayDirectory.ArtifactRef ref, ReplaySegmentReader.DecodedSegment decoded, ReplayIndex index) {
        List<Long> frameOffsets = decoded.frameOffsets();
        long end = decoded.header().uncompressedLength();
        int misplaced = 0;
        for (SeekPoint point : index.points()) {
            if (point.segmentOrdinal() != ref.ordinal()) {
                continue;
            }
            long offset = point.frameOffset();
            if (offset != end && Collections.binarySearch(frameOffsets, offset) < 0) {
                misplaced++;
            }
        }
        if (misplaced > 0) {
            findings.error(replay.index(track).path(),
                    misplaced + " seek points of segment " + ref.ordinal() + " are not at a frame");
        }
    }

    /** The barriers the track's index declares; -1 when the index could not be read. */
    int barriers() {
        return barriers;
    }

    private void checkOrdinals(List<ReplayDirectory.ArtifactRef> refs, String kind) {
        for (int expected = 0; expected < refs.size(); expected++) {
            ReplayDirectory.ArtifactRef ref = refs.get(expected);
            if (ref.ordinal() != expected) {
                findings.error(ref.file().path(), "is " + kind + " " + ref.ordinal() + ", expected " + kind + " " + expected);
            }
        }
    }

    /**
     * Warns once per track and packet type when a segment frame of the scene
     * has a type the adapter never takes from traffic.
     * Checkpoints and the tracks of subjects and containers hold what the adapter built itself, which is
     * not bound to that rule. Diagnostics from before the flag existed leave it
     * unknown.
     */
    private void checkCaptureEligibility(int packetId, String path) {
        if (track.type().content() == TrackType.Content.SCENE
                && names.capturedFromTraffic(packetId).filter(value -> !value).isPresent()
                && reportedNonCapture.add(packetId)) {
            findings.warning(path, "contains " + names.of(packetId)
                    + " frames, but the adapter never captures this packet type");
        }
    }

    private static String subjectKind(TrackSpec track) {
        return track instanceof SubjectTrack state
                ? state.subject().identity().kind().name()
                : null;
    }

    private List<ReplayReport.PacketCount> packetCounts() {
        return packets.entrySet().stream()
                .map(entry -> new ReplayReport.PacketCount(
                        entry.getKey(), name(entry.getKey()), entry.getValue()[0], entry.getValue()[1]))
                .sorted(Comparator.comparingLong(ReplayReport.PacketCount::frames).reversed()
                        .thenComparingInt(ReplayReport.PacketCount::packetId))
                .toList();
    }

    /** A track with data of its own has no packet names, whatever its packet IDs are. */
    private String name(int packetId) {
        return track.type().content() == TrackType.Content.OWN ? "#" + packetId : names.of(packetId);
    }

    /** Buckets from zero up to the last frame; empty ones too, so quiet time stays visible. */
    private List<ReplayReport.Bucket> density() {
        if (buckets.isEmpty()) {
            return List.of();
        }
        List<ReplayReport.Bucket> result = new ArrayList<>();
        BucketState empty = new BucketState();
        for (long index = 0; index <= buckets.lastKey(); index++) {
            BucketState state = buckets.getOrDefault(index, empty);
            result.add(new ReplayReport.Bucket(
                    index * bucketNanos, state.frames, state.bytes, state.ticks.ticks(), state.ticks.peak()));
        }
        return result;
    }

    private static final class BucketState {
        private final TickCounter ticks = new TickCounter();
        private long frames;
        private long bytes;

        void add(long serverTick, int length) {
            frames++;
            bytes += length;
            ticks.add(serverTick);
        }
    }

    /**
     * Counts frames per server tick. Frames of one tick are adjacent in a
     * track, so a change of tick starts the next count.
     */
    private static final class TickCounter {
        private long tick;
        private long ticks;
        private int current;
        private int peak;

        void add(long serverTick) {
            if (ticks == 0L || serverTick != tick) {
                tick = serverTick;
                current = 0;
                ticks++;
            }
            current++;
            peak = Math.max(peak, current);
        }

        long ticks() {
            return ticks;
        }

        int peak() {
            return peak;
        }
    }
}
