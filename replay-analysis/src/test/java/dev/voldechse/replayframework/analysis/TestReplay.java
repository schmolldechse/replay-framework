package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointWriter;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.segment.ReplaySegmentWriter;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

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
    static final TrackDescriptor TRACK = TrackDescriptor.global(0);

    private TestReplay() {
    }

    static Path write(Path root) throws IOException {
        List<List<RawPacketFrame>> segments = List.of(
                List.of(frame(0L, 1, 7, 10), frame(1_000L, 1, 7, 10), frame(2_000L, 1, 7, 10),
                        frame(SECOND / 2, 2, 9, 30)),
                List.of(frame(3 * SECOND, 60, 7, 5), frame(3 * SECOND + 1, 60, 7, 5)));
        List<ReplayManifest.ArtifactFile> files = new ArrayList<>();
        for (int ordinal = 0; ordinal < segments.size(); ordinal++) {
            String path = "tracks/0/segments/%08d.segment".formatted(ordinal);
            try (ReplaySegmentWriter writer = new ReplaySegmentWriter(root.resolve(path), ADAPTER, TRACK)) {
                for (RawPacketFrame frame : segments.get(ordinal)) {
                    writer.append(frame);
                }
                writer.finish();
            }
            files.add(file(root, ReplayManifest.ArtifactType.SEGMENT, path));
        }
        long[] checkpointTimes = {0L, 3 * SECOND};
        for (int ordinal = 0; ordinal < checkpointTimes.length; ordinal++) {
            String path = "tracks/0/checkpoints/%08d.checkpoint".formatted(ordinal);
            new ReplayCheckpointWriter(root.resolve(path), ADAPTER, TRACK)
                    .write(new ReplayCheckpoint(ordinal, checkpointTimes[ordinal], List.of()));
            files.add(file(root, ReplayManifest.ArtifactType.CHECKPOINT, path));
        }
        new ReplayIndexWriter().write(root.resolve("tracks/0/index.bin"),
                ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L), new SeekPoint(3 * SECOND, 1, 1, 0L))));
        files.add(file(root, ReplayManifest.ArtifactType.INDEX, "tracks/0/index.bin"));
        new ReplayManifestCodec().write(root.resolve("manifest.json"), ReplayManifest.of(
                new UUID(0, 1).toString(), ADAPTER, 777, "f".repeat(64), 1, 3 * SECOND + 1, List.of(TRACK), files));
        return root;
    }

    private static RawPacketFrame frame(long elapsed, long tick, int packetId, int bytes) {
        return new RawPacketFrame(elapsed, tick, 0, PacketPhase.PLAY, packetId, new byte[bytes]);
    }

    private static ReplayManifest.ArtifactFile file(Path root, ReplayManifest.ArtifactType type, String path)
            throws IOException {
        byte[] bytes = Files.readAllBytes(root.resolve(path));
        try {
            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            return new ReplayManifest.ArtifactFile(type, path, bytes.length, sha);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
