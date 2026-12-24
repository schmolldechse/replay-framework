package dev.voldechse.replayframework.format.golden;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.luben.zstd.ZstdInputStream;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.ReplayFormatVersions.Artifact;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointWriter;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnosticsCodec;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.segment.ReplaySegmentWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The format is what the golden replays are made of, not what the current code happens to write. */
class GoldenReplayTest {

    private static final byte[] ZSTANDARD = {0x28, (byte) 0xB5, 0x2F, (byte) 0xFD};

    @TempDir
    private Path directory;
    private List<GoldenReplays.GoldenReplay> replays;

    @BeforeEach
    void copy() throws IOException {
        replays = GoldenReplays.copyTo(directory.resolve("golden"));
        assertFalse(replays.isEmpty());
    }

    /** A file that is read and written again has the same bytes, or the version of its kind has to change. */
    @Test
    void whatIsReadIsWrittenTheSame() throws IOException {
        for (GoldenReplays.GoldenReplay replay : replays) {
            byte[] json = Files.readAllBytes(replay.files().resolve("manifest.json"));
            ReplayManifest manifest = new ReplayManifestCodec().decode(json);
            assertArrayEquals(json, new ReplayManifestCodec().encode(manifest), replay.name());

            Set<ReplayManifest.ArtifactType> kinds = EnumSet.noneOf(ReplayManifest.ArtifactType.class);
            for (ReplayManifest.ArtifactFile file : manifest.files()) {
                kinds.add(file.type());
                Path source = replay.files().resolve(file.path());
                Path written = directory.resolve("written").resolve(replay.name()).resolve(file.path());
                write(file, manifest, source, written);
                assertArrayEquals(unpacked(source), unpacked(written), replay.name() + " " + file.path());
            }
            assertTrue(kinds.containsAll(EnumSet.allOf(ReplayManifest.ArtifactType.class)), replay.name());
        }
    }

    /** Raising a version without a replay of it, or dropping one that is still read, fails here. */
    @Test
    void everyVersionThatIsReadHasAReplay() throws IOException {
        Map<Artifact, Set<Integer>> found = new EnumMap<>(Artifact.class);
        for (GoldenReplays.GoldenReplay replay : replays) {
            ReplayManifest manifest = new ReplayManifestCodec().read(replay.files().resolve("manifest.json"));
            found.computeIfAbsent(Artifact.MANIFEST, kind -> new TreeSet<>()).add(manifest.format());
            for (ReplayManifest.ArtifactFile file : manifest.files()) {
                Artifact kind = switch (file.type()) {
                    case INDEX -> Artifact.INDEX;
                    case SEGMENT -> Artifact.SEGMENT;
                    case CHECKPOINT -> Artifact.CHECKPOINT;
                    case FEATURE -> null;
                };
                if (kind != null) {
                    // The version is the byte after the four that name the kind.
                    int version = Files.readAllBytes(replay.files().resolve(file.path()))[4];
                    found.computeIfAbsent(kind, added -> new TreeSet<>()).add(version);
                }
            }
        }
        for (Artifact kind : Artifact.values()) {
            for (int version = kind.oldestReadable(); version <= kind.current(); version++) {
                assertTrue(found.getOrDefault(kind, Set.of()).contains(version),
                        "no golden replay has " + kind + " version " + version);
            }
        }
    }

    private static void write(ReplayManifest.ArtifactFile file, ReplayManifest manifest, Path source, Path target)
            throws IOException {
        switch (file.type()) {
            case INDEX -> new ReplayIndexWriter().write(target, new ReplayIndexReader().read(source));
            case SEGMENT -> {
                try (ReplaySegmentWriter writer = new ReplaySegmentWriter(target, manifest.adapterId())) {
                    for (RawPacketFrame frame : new ReplaySegmentReader().read(source).frames()) {
                        writer.append(frame);
                    }
                    writer.finish();
                }
            }
            case CHECKPOINT -> new ReplayCheckpointWriter(target, manifest.adapterId())
                    .write(new ReplayCheckpointReader().read(source));
            case FEATURE -> new RecordingDiagnosticsCodec().write(
                    target, new RecordingDiagnosticsCodec().read(source));
        }
    }

    /**
     * The bytes of a file with its compressed part unpacked: another version
     * of the library may compress the same content into other bytes.
     */
    private static byte[] unpacked(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        for (int start = 0; start <= bytes.length - ZSTANDARD.length; start++) {
            if (Arrays.equals(bytes, start, start + ZSTANDARD.length, ZSTANDARD, 0, ZSTANDARD.length)) {
                ByteArrayOutputStream unpacked = new ByteArrayOutputStream();
                unpacked.write(bytes, 0, start);
                try (ZstdInputStream body = new ZstdInputStream(
                        new ByteArrayInputStream(bytes, start, bytes.length - start))) {
                    body.transferTo(unpacked);
                }
                return unpacked.toByteArray();
            }
        }
        return bytes;
    }
}
