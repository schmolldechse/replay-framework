package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * One pass over a track: the index first, so seek points can be checked
 * while each segment is decoded, then the segments, then the checkpoints.
 */
final class TrackAnalysis {

    /** Counts over every track, for the verification summary. */
    static final class Totals {
        int segments;
        int checkpoints;
        long seekPoints;
    }

    private final ReplayDirectory replay;
    private final TrackDescriptor track;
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

    TrackAnalysis(
            ReplayDirectory replay,
            TrackDescriptor track,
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
        checkOrdinals(checkpointRefs, "checkpoint");
        Map<Integer, long[]> seekOffsets = readIndex(segmentRefs.size(), checkpointRefs.size());

        List<ReplayReport.SegmentReport> segments = new ArrayList<>();
        long previousEnd = -1L;
        for (ReplayDirectory.ArtifactRef ref : segmentRefs) {
            totals.segments++;
            ReplaySegmentReader.DecodedSegment decoded;
            long started = System.nanoTime();
            try {
                decoded = new ReplaySegmentReader().read(replay.path(ref.file()), track);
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
            checkSeekPoints(ref, decoded, seekOffsets.get(ref.ordinal()));
            segments.add(measure(ref, decoded, decodeMicros));
        }

        for (ReplayDirectory.ArtifactRef ref : checkpointRefs) {
            totals.checkpoints++;
            try {
                ReplayCheckpoint checkpoint = new ReplayCheckpointReader().read(replay.path(ref.file()), track);
                if (checkpoint.ordinal() != ref.ordinal()) {
                    findings.error(ref.file().path(),
                            "holds ordinal " + checkpoint.ordinal() + ", its name says " + ref.ordinal());
                }
                for (RawPacketFrame frame : checkpoint.initializationFrames()) {
                    checkCaptureEligibility(frame.packetId(), ref.file().path());
                }
            } catch (IOException exception) {
                findings.error(ref.file().path(), "cannot be read: " + exception.getMessage());
            }
        }

        return new ReplayReport.TrackReport(
                track.id(),
                track.kind().name(),
                label,
                track.world().orElse(null),
                track.subject().map(subject -> subject.kind().name()).orElse(null),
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

    private ReplayReport.SegmentReport measure(
            ReplayDirectory.ArtifactRef ref, ReplaySegmentReader.DecodedSegment decoded, long decodeMicros) {
        TickCounter ticks = new TickCounter();
        long bytes = 0L;
        for (RawPacketFrame frame : decoded.frames()) {
            int length = frame.payloadLength();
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
     * Reads the index and checks what does not need the segments; returns
     * the frame offsets of the seek points per segment ordinal, sorted.
     */
    private Map<Integer, long[]> readIndex(int segmentCount, int checkpointCount) {
        String path = replay.index(track).path();
        ReplayIndex index;
        try {
            index = new ReplayIndexReader().read(replay.path(replay.index(track)));
        } catch (IOException exception) {
            findings.error(path, "cannot be read: " + exception.getMessage());
            return Map.of();
        }
        Map<Integer, List<Long>> offsets = new HashMap<>();
        for (SeekPoint point : index.points()) {
            totals.seekPoints++;
            if (point.checkpointOrdinal() >= checkpointCount) {
                findings.error(path, "point at " + point.elapsedNanos() + " ns names checkpoint "
                        + point.checkpointOrdinal() + " of " + checkpointCount);
            }
            int ordinal = point.segmentOrdinal();
            if (ordinal == segmentCount && point.frameOffset() == 0L) {
                // The frames after this point were never written.
                continue;
            }
            if (ordinal >= segmentCount) {
                findings.error(path, "point at " + point.elapsedNanos() + " ns names segment "
                        + ordinal + " of " + segmentCount);
                continue;
            }
            offsets.computeIfAbsent(ordinal, key -> new ArrayList<>()).add(point.frameOffset());
        }
        Map<Integer, long[]> sorted = new HashMap<>();
        offsets.forEach((ordinal, values) -> {
            long[] array = values.stream().mapToLong(Long::longValue).toArray();
            Arrays.sort(array);
            sorted.put(ordinal, array);
        });
        return sorted;
    }

    /** A seek point must start at a frame of its segment, or at its end. */
    private void checkSeekPoints(
            ReplayDirectory.ArtifactRef ref, ReplaySegmentReader.DecodedSegment decoded, long[] offsets) {
        if (offsets == null) {
            return;
        }
        List<Long> frameOffsets = decoded.frameOffsets();
        long end = decoded.header().uncompressedLength();
        int misplaced = 0;
        for (long offset : offsets) {
            if (offset != end && Collections.binarySearch(frameOffsets, offset) < 0) {
                misplaced++;
            }
        }
        if (misplaced > 0) {
            findings.error(replay.index(track).path(),
                    misplaced + " seek points of segment " + ref.ordinal() + " are not at a frame");
        }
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
     * Warns once per track and packet type when a frame was written although
     * the adapter declared that it never captures this type. Diagnostics from
     * before the capture flag existed leave the eligibility unknown.
     */
    private void checkCaptureEligibility(int packetId, String path) {
        if (names.captureByDefault(packetId).filter(value -> !value).isPresent()
                && reportedNonCapture.add(packetId)) {
            findings.warning(path, "contains " + names.of(packetId)
                    + " frames, but the adapter never captures this packet type");
        }
    }

    private List<ReplayReport.PacketCount> packetCounts() {
        return packets.entrySet().stream()
                .map(entry -> new ReplayReport.PacketCount(
                        entry.getKey(), names.of(entry.getKey()), entry.getValue()[0], entry.getValue()[1]))
                .sorted(Comparator.comparingLong(ReplayReport.PacketCount::frames).reversed()
                        .thenComparingInt(ReplayReport.PacketCount::packetId))
                .toList();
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
