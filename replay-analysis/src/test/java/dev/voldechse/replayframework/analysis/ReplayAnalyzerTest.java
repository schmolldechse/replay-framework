package dev.voldechse.replayframework.analysis;

import static dev.voldechse.replayframework.analysis.TestReplay.SECOND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointWriter;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.subject.SubjectSpec;
import dev.voldechse.replayframework.format.track.type.SubjectTrack;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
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
        assertEquals(TestReplay.ADAPTER, report.requirements().adapterId());
        assertEquals(4, report.replay().files());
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
        assertEquals(new ReplayReport.Verification(4, 2, 1, 2, List.of()), verification);
    }

    @Test
    void warnsAboutFramesTheAdapterNeverCaptures() throws Exception {
        TestReplay.write(root);
        TestReplay.addDiagnostics(root, List.of(TestReplay.TRACK), List.of(
                new RecordingDiagnostics.PacketType(
                        7, "play.clientbound.minecraft:block_update", "STATEFUL", true),
                new RecordingDiagnostics.PacketType(
                        9, "play.clientbound.minecraft:keep_alive", "CONTROL", false)));

        ReplayReport report = analyze();

        assertTrue(report.verification().findings().stream()
                .anyMatch(finding -> finding.severity() == ReplayReport.Severity.WARNING
                        && finding.message().contains("keep_alive")));
        assertFalse(report.verification().findings().stream()
                .anyMatch(finding -> finding.message().contains("block_update")));
    }

    @Test
    void stateTracksMayHoldPacketTypesNotTakenFromTraffic() throws Exception {
        TrackSpec state = new SubjectTrack(new TrackId(1), new SubjectSpec.Player(UUID.randomUUID(), "Steve"), List.of());
        TestReplay.write(root, List.of(state));
        TestReplay.addDiagnostics(root, List.of(TestReplay.TRACK, state), List.of(
                new RecordingDiagnostics.PacketType(
                        7, "play.clientbound.minecraft:container_set_slot", "STATEFUL", false),
                new RecordingDiagnostics.PacketType(
                        9, "play.clientbound.minecraft:set_held_slot", "STATEFUL", false)));

        List<String> warned = analyze().verification().findings().stream()
                .filter(finding -> finding.message().contains("never captures"))
                .map(ReplayReport.Finding::path)
                .toList();

        assertFalse(warned.isEmpty(), "the global track is still warned about");
        assertTrue(warned.stream().allMatch(path -> path.startsWith("tracks/0/")), warned.toString());
    }

    @Test
    void checkpointsMayHoldPacketTypesNotTakenFromTraffic() throws Exception {
        TestReplay.write(root);
        TestReplay.addDiagnostics(root, List.of(TestReplay.TRACK), List.of(
                new RecordingDiagnostics.PacketType(
                        TestReplay.CHECKPOINT_PACKET,
                        "play.clientbound.minecraft:set_simulation_distance", "STATEFUL", false)));

        assertEquals(List.of(), analyze().verification().findings());
    }

    @Test
    void findsChangedMissingAndUnlistedFiles() throws Exception {
        TestReplay.write(root);
        Files.write(root.resolve("tracks/0/segments/00000001.segment"), new byte[] {0}, StandardOpenOption.APPEND);
        Files.delete(root.resolve("tracks/0/checkpoints/00000000.checkpoint"));
        Files.writeString(root.resolve("notes.txt"), "left behind");

        ReplayReport report = analyze();

        assertFalse(report.verification().passed());
        Map<String, ReplayReport.Finding> byPath = report.verification().findings().stream()
                .collect(Collectors.toMap(ReplayReport.Finding::path, Function.identity(), (first, second) -> first));
        assertEquals(ReplayReport.Severity.ERROR, byPath.get("tracks/0/segments/00000001.segment").severity());
        assertEquals(ReplayReport.Severity.ERROR, byPath.get("tracks/0/checkpoints/00000000.checkpoint").severity());
        assertEquals(ReplayReport.Severity.WARNING, byPath.get("notes.txt").severity());
        assertEquals(4L, report.tracks().getFirst().frames(), "the intact segment is still measured");
    }

    @Test
    void findsAnIndexThatContradictsTheCheckpointFilesOrSegments() throws Exception {
        TestReplay.write(root);
        TrackSpec track = TestReplay.TRACK;
        // The index says the second barrier has a checkpoint, and describes the
        // first segment with a window the segment does not have.
        Files.delete(root.resolve("tracks/0/index.bin"));
        new dev.voldechse.replayframework.format.index.ReplayIndexWriter().write(
                root.resolve("tracks/0/index.bin"),
                dev.voldechse.replayframework.format.index.ReplayIndex.of(
                        List.of(new dev.voldechse.replayframework.format.index.SeekPoint(0, 0L, true),
                                new dev.voldechse.replayframework.format.index.SeekPoint(1, 0L, true)),
                        List.of(new dev.voldechse.replayframework.format.index.SegmentWindow(0L, SECOND, 4L),
                                new dev.voldechse.replayframework.format.index.SegmentWindow(
                                        3 * SECOND, 3 * SECOND + 1, 2L))));

        List<ReplayReport.Finding> findings = analyze().verification().findings().stream()
                .filter(finding -> finding.severity() == ReplayReport.Severity.ERROR)
                .filter(finding -> finding.path().equals("tracks/0/index.bin"))
                .toList();

        assertEquals(track.id().value(), 0);
        assertTrue(findings.stream().anyMatch(finding -> finding.message().contains("barrier 1")), findings.toString());
        assertTrue(findings.stream().anyMatch(finding -> finding.message().contains("segment 0")), findings.toString());
    }

    @Test
    void findsACheckpointWhoseBaseLacksWhatItTakesFromIt() throws Exception {
        TestReplay.write(root);
        Path checkpoint = root.resolve("tracks/0/checkpoints/00000001.checkpoint");
        new ReplayCheckpointWriter(checkpoint, TestReplay.ADAPTER).write(new ReplayCheckpoint(
                1, OptionalInt.of(0), List.of(new StatePart(12L, List.of())), List.of()));
        TestReplay.list(root, checkpoint);

        assertTrue(analyze().verification().findings().stream()
                .filter(finding -> finding.path().endsWith("00000001.checkpoint"))
                .anyMatch(finding -> finding.message().contains("does not have them")));
    }

    @Test
    void reportsRoundTripThroughJson() throws Exception {
        TestReplay.write(root);
        ReplayReport report = analyze();
        ReplayReportCodec codec = new ReplayReportCodec();

        assertEquals(report, codec.decode(codec.encode(report)));
    }

    @Test
    void reportsHaveTheBytesGsonWrote() throws Exception {
        TestReplay.write(root, SUBJECTS);
        TestReplay.addDiagnostics(root, SUBJECTS);
        ReplayReport report = analyze();
        // the writer of report.json before the document kit
        Gson beforeTheKit = new GsonBuilder().disableHtmlEscaping().create();

        assertEquals(beforeTheKit.toJson(report),
                new String(new ReplayReportCodec().encode(report), StandardCharsets.UTF_8));
    }

    private static final UUID PLAYER_ID = UUID.fromString("20fe3b8d-3ad6-4ff6-9daf-90c682fbaedd");
    private static final UUID PIGLIN_ID = UUID.fromString("4b18d5e9-df60-4459-8384-71a463e59d1f");
    private static final UUID NAMED_ID = UUID.fromString("c5298a48-5e37-4249-9e45-6313aae39e65");
    private static final UUID SECOND_NAMED_ID = UUID.fromString("c7d964c6-ea9c-46ae-89bd-07adcba86e4d");
    private static final List<TrackSpec> SUBJECTS = List.of(
            new WorldTrack(new TrackId(1), "myserver:arena", new WorldDimension("minecraft:overworld", -64, 384)),
            new SubjectTrack(new TrackId(2), new SubjectSpec.Player(PLAYER_ID, "Steve"), List.of()),
            new SubjectTrack(new TrackId(3), new SubjectSpec.Entity(PIGLIN_ID, "minecraft:piglin", ""), List.of()),
            new SubjectTrack(new TrackId(4), new SubjectSpec.Entity(NAMED_ID, "minecraft:mule", "Steve's mule"), List.of()),
            new SubjectTrack(new TrackId(5), new SubjectSpec.Entity(SECOND_NAMED_ID, "minecraft:donkey", "Bank of Steve"), List.of()));

    @Test
    void namesTheTracksButNeverShowsAUuid() throws Exception {
        TestReplay.write(root, SUBJECTS);

        ReplayReport report = analyze();
        String json = new String(new ReplayReportCodec().encode(report), StandardCharsets.UTF_8);

        assertEquals(List.of("Global", "myserver:arena", "Steve", "Piglin", "Steve's mule (Mule)",
                        "Bank of Steve (Donkey)"),
                report.tracks().stream().map(ReplayReport.TrackReport::label).toList());
        assertEquals(Arrays.asList(null, null, "PLAYER", "ENTITY", "ENTITY", "ENTITY"),
                report.tracks().stream().map(ReplayReport.TrackReport::subjectKind).toList());
        assertEquals("myserver:arena", report.tracks().get(1).world());
        for (UUID id : List.of(PLAYER_ID, PIGLIN_ID, NAMED_ID, SECOND_NAMED_ID)) {
            assertFalse(json.contains(id.toString()), json);
        }
    }

    @Test
    void numbersEntitiesOfOneTypeThatNobodyNamed() throws Exception {
        TestReplay.write(root, List.of(
                new SubjectTrack(new TrackId(1), new SubjectSpec.Entity(PIGLIN_ID, "minecraft:piglin", ""), List.of()),
                new SubjectTrack(new TrackId(2), new SubjectSpec.Entity(NAMED_ID, "minecraft:piglin", ""), List.of()),
                new SubjectTrack(new TrackId(3), new SubjectSpec.Entity(SECOND_NAMED_ID, "minecraft:mule", ""), List.of())));

        assertEquals(List.of("Global", "Piglin 1", "Piglin 2", "Mule"),
                analyze().tracks().stream().map(ReplayReport.TrackReport::label).toList());
    }

    @Test
    void embeddedRecordingDiagnosticsUseTheSameLabels() throws Exception {
        TestReplay.write(root, SUBJECTS);
        TestReplay.addDiagnostics(root, SUBJECTS);

        ReplayReport report = analyze();
        String json = new String(new ReplayReportCodec().encode(report), StandardCharsets.UTF_8);

        assertEquals(List.of("myserver:arena", "Steve", "Piglin", "Steve's mule (Mule)", "Bank of Steve (Donkey)"),
                report.recording().tracks().stream().map(RecordingDiagnostics.TrackStatistics::label).toList());
    }

    @Test
    void findingsDoNotNameTheDirectoryOfTheReplay() throws Exception {
        TestReplay.write(root);
        Files.delete(root.resolve("tracks/0/segments/00000001.segment"));

        List<ReplayReport.Finding> findings = analyze().verification().findings();

        assertTrue(findings.size() > 1, findings.toString());
        for (ReplayReport.Finding finding : findings) {
            assertFalse(finding.message().contains(root.getFileName().toString()), finding.message());
        }
    }
}
