package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointWriter;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnosticsCodec;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.segment.ReplaySegmentWriter;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * Writes a small replay with the format writers: one global track, two
 * segments and two checkpoints.
 *
 * <p>Segment 0 holds tick 1 (3 frames of packet 7) and tick 2 (1 frame of
 * packet 9) within the first second; segment 1 holds tick 60 (2 frames of
 * packet 7) at 3 seconds, so the second and third second are empty.</p>
 */
final class TestReplay {

    static final long SECOND = 1_000_000_000L;
    static final String ADAPTER = "paper-26.3";
    static final TrackSpec TRACK = new GlobalTrack(new TrackId(0));
    /** The packet type only the checkpoints hold. */
    static final int CHECKPOINT_PACKET = 8;

    private TestReplay() {
    }

    static Path write(Path root) throws IOException {
        return write(root, List.of());
    }

    /** Packet 7 is one an adapter records, packet 9 one it does not. */
    private static final PayloadNumbers NUMBERS = new PayloadNumbers(
            IntStream.range(0, 10).mapToObj(id -> switch (id) {
                case 7 -> "minecraft:block_update";
                case 9 -> "minecraft:keep_alive";
                default -> "minecraft:packet_" + id;
            }).toList(), Map.of());

    /** Like {@link #write(Path)}, with more tracks of the same layout. */
    static Path write(Path root, List<TrackSpec> additional) throws IOException {
        List<TrackSpec> tracks = new ArrayList<>();
        tracks.add(TRACK);
        tracks.addAll(additional);
        List<ReplayManifest.ArtifactFile> files = new ArrayList<>();
        for (TrackSpec track : tracks) {
            writeTrack(root, track, files);
        }
        new ReplayManifestCodec().write(root.resolve("manifest.json"), ReplayManifest.of(
                new UUID(0, 1).toString(), ADAPTER, 777, NUMBERS, 1, 3 * SECOND + 1,
                BarrierTimeline.ofTimes(List.of(0L, 3 * SECOND)), tracks, files));
        return root;
    }

    private static void writeTrack(Path root, TrackSpec track, List<ReplayManifest.ArtifactFile> files)
            throws IOException {
        List<List<RawPacketFrame>> segments = List.of(
                List.of(frame(0L, 1, 7, 10), frame(1_000L, 1, 7, 10), frame(2_000L, 1, 7, 10),
                        frame(SECOND / 2, 2, 9, 30)),
                List.of(frame(3 * SECOND, 60, 7, 5), frame(3 * SECOND + 1, 60, 7, 5)));
        for (int ordinal = 0; ordinal < segments.size(); ordinal++) {
            String path = track.directory() + "/segments/%08d.segment".formatted(ordinal);
            try (ReplaySegmentWriter writer = new ReplaySegmentWriter(root.resolve(path), ADAPTER)) {
                for (RawPacketFrame frame : segments.get(ordinal)) {
                    writer.append(new RawPacketFrame(
                            frame.elapsedNanos(), frame.serverTick(), frame.sequence(), frame.packetId(), frame.payload()));
                }
                writer.finish();
            }
            files.add(file(root, ReplayManifest.ArtifactType.SEGMENT, path));
        }
        // The first barrier has content; the track has none at the second, so that barrier has no file.
        String checkpoint = track.directory() + "/checkpoints/%08d.checkpoint".formatted(0);
        new ReplayCheckpointWriter(root.resolve(checkpoint), ADAPTER)
                .write(new ReplayCheckpoint(0, StatePart.single(List.of(new RawPacketFrame(
                        0L, 1, 0, CHECKPOINT_PACKET, PacketPayload.copyOf(new byte[10])))), List.of()));
        files.add(file(root, ReplayManifest.ArtifactType.CHECKPOINT, checkpoint));
        String index = track.directory() + "/index.bin";
        new ReplayIndexWriter().write(root.resolve(index), ReplayIndex.of(
                List.of(new SeekPoint(0, 0L, true), new SeekPoint(1, 0L, false)),
                List.of(new SegmentWindow(0L, SECOND / 2, 4L), new SegmentWindow(3 * SECOND, 3 * SECOND + 1, 2L))));
        files.add(file(root, ReplayManifest.ArtifactType.INDEX, index));
    }

    /** Adds recording diagnostics that carry the labels of the tracks as they are. */
    static void addDiagnostics(Path root, List<TrackSpec> tracks) throws IOException {
        addDiagnostics(root, tracks, List.of());
    }

    /** Adds recording diagnostics with the given packet table and the track labels. */
    static void addDiagnostics(
            Path root,
            List<TrackSpec> tracks,
            List<RecordingDiagnostics.PacketType> packets) throws IOException {
        List<RecordingDiagnostics.TrackStatistics> statistics = tracks.stream()
                .map(track -> new RecordingDiagnostics.TrackStatistics(
                        track.id().value(), track.type().id(), track.displayName(), 0L, 0L, 0, 0, List.of(), List.of()))
                .toList();
        new RecordingDiagnosticsCodec().write(root.resolve(RecordingDiagnostics.PATH), new RecordingDiagnostics(
                RecordingDiagnostics.SCHEMA,
                new RecordingDiagnostics.Environment("test", ADAPTER, 777, 1, null, null, null, null),
                new RecordingDiagnostics.Limits(1L, null, null, null, null, null, null, 1L),
                packets, statistics, new RecordingDiagnostics.Health(0L, null, 0L), List.of()));
        byte[] bytes = Files.readAllBytes(root.resolve(RecordingDiagnostics.PATH));
        list(root, ReplayManifest.ArtifactFile.ofFeature(
                ReplayFeatures.DIAGNOSTICS, RecordingDiagnostics.PATH, bytes.length, sha256(bytes)));
    }

    /** Lists a checkpoint that was written into the replay afterwards. */
    static void list(Path root, Path checkpoint) throws IOException {
        list(root, file(root, ReplayManifest.ArtifactType.CHECKPOINT,
                root.relativize(checkpoint).toString().replace('\\', '/')));
    }

    private static void list(Path root, ReplayManifest.ArtifactFile added) throws IOException {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        ReplayManifest manifest = codec.read(root.resolve("manifest.json"));
        Files.delete(root.resolve("manifest.json"));
        List<ReplayManifest.ArtifactFile> files = new ArrayList<>(manifest.files());
        files.add(added);
        codec.write(root.resolve("manifest.json"), ReplayManifest.of(
                manifest.replayId(), manifest.adapterId(), manifest.protocolVersion(), manifest.numbers(),
                manifest.payloadVersion(), manifest.durationNanos(), manifest.barriers(), manifest.tracks(), files));
    }

    private static RawPacketFrame frame(long elapsed, long tick, int packetId, int bytes) {
        return new RawPacketFrame(elapsed, tick, 0, packetId, PacketPayload.copyOf(new byte[bytes]));
    }

    private static ReplayManifest.ArtifactFile file(Path root, ReplayManifest.ArtifactType type, String path)
            throws IOException {
        byte[] bytes = Files.readAllBytes(root.resolve(path));
        return new ReplayManifest.ArtifactFile(type, path, bytes.length, sha256(bytes));
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
