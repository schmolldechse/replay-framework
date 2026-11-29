package dev.voldechse.replayframework.analysis;

import static dev.voldechse.replayframework.analysis.TestReplay.SECOND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReplayAnalyzerTest {

    @TempDir
    Path root;

    private ReplayReport analyze() throws Exception {
        return new ReplayAnalyzer("test", ReplayAnalyzer.DEFAULT_BUCKET).analyze(ReplayDirectory.open(root));
    }

    @Test
    void reportsWhatPlayingNeeds() throws Exception {
        TestReplay.write(root);

        ReplayReport report = analyze();

        assertEquals(ReplayReport.SCHEMA, report.schema());
        assertTrue(report.requirements().formatReadable());
        assertEquals(TestReplay.ADAPTER, report.requirements().adapterId());
        assertEquals(5, report.replay().files());
        assertNull(report.recording(), "the test replay was recorded without diagnostics");
    }

    @Test
    void measuresSegmentsWithTicksAndPeakFramesPerTick() throws Exception {
        TestReplay.write(root);

        ReplayReport.TrackReport track = analyze().tracks().getFirst();

        assertEquals(6L, track.frames());
        assertEquals(3L, track.ticks());
        assertEquals(3, track.peakFramesPerTick());
        assertEquals(List.of(4L, 2L), track.segments().stream().map(ReplayReport.SegmentReport::frames).toList());
        assertEquals(List.of(3, 2), track.segments().stream().map(ReplayReport.SegmentReport::peakFramesPerTick).toList());
        assertEquals(60L, track.segments().getFirst().payloadBytes());
        assertEquals(3 * SECOND, track.segments().get(1).startNanos());
    }

    @Test
    void countsPacketTypesMostFrequentFirst() throws Exception {
        TestReplay.write(root);

        List<ReplayReport.PacketCount> packets = analyze().tracks().getFirst().packets();

        assertEquals(List.of(new ReplayReport.PacketCount(7, "#7", 5, 40), new ReplayReport.PacketCount(9, "#9", 1, 30)),
                packets);
    }

    @Test
    void densityKeepsEmptyBuckets() throws Exception {
        TestReplay.write(root);

        List<ReplayReport.Bucket> density = analyze().tracks().getFirst().density();

        assertEquals(List.of(4L, 0L, 0L, 2L), density.stream().map(ReplayReport.Bucket::frames).toList());
        assertEquals(List.of(3, 0, 0, 2), density.stream().map(ReplayReport.Bucket::peakFramesPerTick).toList());
        assertEquals(List.of(0L, 2L), new ReplayAnalyzer("test", Duration.ofSeconds(2)).analyze(ReplayDirectory.open(root))
                .tracks().getFirst().density().stream().map(ReplayReport.Bucket::startNanos)
                .map(start -> start / SECOND).toList());
    }

    @Test
    void anIntactReplayPassesVerification() throws Exception {
        TestReplay.write(root);

        ReplayReport.Verification verification = analyze().verification();

        assertTrue(verification.passed(), verification.findings().toString());
        assertEquals(new ReplayReport.Verification(5, 2, 2, 2, List.of()), verification);
    }

    @Test
    void findsChangedMissingAndUnlistedFiles() throws Exception {
        TestReplay.write(root);
        Files.write(root.resolve("tracks/0/segments/00000001.segment"), new byte[] {0}, StandardOpenOption.APPEND);
        Files.delete(root.resolve("tracks/0/checkpoints/00000001.checkpoint"));
        Files.writeString(root.resolve("notes.txt"), "left behind");

        ReplayReport report = analyze();

        assertFalse(report.verification().passed());
        Map<String, ReplayReport.Finding> byPath = report.verification().findings().stream()
                .collect(Collectors.toMap(ReplayReport.Finding::path, Function.identity(), (first, second) -> first));
        assertEquals(ReplayReport.Severity.ERROR, byPath.get("tracks/0/segments/00000001.segment").severity());
        assertEquals(ReplayReport.Severity.ERROR, byPath.get("tracks/0/checkpoints/00000001.checkpoint").severity());
        assertEquals(ReplayReport.Severity.WARNING, byPath.get("notes.txt").severity());
        assertEquals(4L, report.tracks().getFirst().frames(), "the intact segment is still measured");
    }

    @Test
    void reportsRoundTripThroughJson() throws Exception {
        TestReplay.write(root);
        ReplayReport report = analyze();
        ReplayReportCodec codec = new ReplayReportCodec();

        assertEquals(report, codec.decode(codec.encode(report)));
    }
}
