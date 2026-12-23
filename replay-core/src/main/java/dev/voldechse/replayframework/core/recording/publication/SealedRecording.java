package dev.voldechse.replayframework.core.recording.publication;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.core.recording.track.TrackWriter;
import dev.voldechse.replayframework.core.recording.writer.RecordingSegmentAppender;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import dev.voldechse.replayframework.format.internal.AtomicFiles;
import dev.voldechse.replayframework.format.internal.Json;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The durable form of a sealed recording: what is left in its workspace when
 * the writer is done and before the replay is published.
 *
 * <p>The seal is the only source publication reads, on the first attempt, on
 * every retry and after a restart. It consists of one {@code index.bin} per
 * track, {@code tracks.json} (the track descriptors, as a manifest without
 * files, with the adapter that recorded) and {@code sealed.json}, which is
 * written last and commits the seal.
 * It is local to the server and not part of the replay format.</p>
 */
final class SealedRecording {
    static final String SEAL_FILE = "sealed.json";
    static final String TRACKS_FILE = "tracks.json";
    private static final int VERSION = 1;
    private static final dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier VERIFIER =
            new dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier();
    private static final String WHAT = "sealed recording";

    private SealedRecording() {
    }

    /** Whether the workspace holds a committed seal. */
    static boolean exists(Path workspace) {
        return Files.isRegularFile(workspace.resolve(SEAL_FILE), LinkOption.NOFOLLOW_LINKS);
    }

    /**
     * What a seal holds besides the files.
     *
     * @param recordedWith the adapter that recorded; after a server update another one can be active
     */
    record Seal(
            RecordingSegmentAppender.RecordingArtifacts artifacts,
            ReplayCompletionReason reason,
            List<Marker> markers,
            RecordedWith recordedWith) {
    }

    /** The identity of the adapter a recording was made with, as the manifest of the replay names it. */
    record RecordedWith(String adapterId, int protocolVersion, PayloadNumbers numbers, int payloadVersion) {
        private static RecordedWith of(ReplayManifest manifest) {
            return new RecordedWith(
                    manifest.adapterId(),
                    manifest.protocolVersion(),
                    manifest.numbers(),
                    manifest.payloadVersion());
        }
    }

    /** Writes the seal of a recording unless the workspace already has one. */
    static void write(
            dev.voldechse.replayframework.api.id.ReplayId replayId,
            RecordingSegmentAppender.RecordingArtifacts artifacts,
            ReplayCompletionReason reason,
            List<Marker> markers,
            AdapterDescriptor adapter,
            ReplayIndexWriter indexWriter,
            ReplayManifestCodec manifestCodec) throws IOException {
        Path workspace = artifacts.workspace();
        if (exists(workspace)) {
            return;
        }
        List<ReplayManifest.ArtifactFile> indexes = new ArrayList<>();
        for (TrackWriter.TrackArtifacts track : artifacts.tracks()) {
            Path index = workspace.resolve(track.spec().directory()).resolve("index.bin");
            Files.deleteIfExists(index);
            indexWriter.write(index, track.index());
            indexes.add(VERIFIER.describe(
                    ReplayManifest.ArtifactType.INDEX, track.spec().directory() + "/index.bin", index));
        }
        Path tracksFile = workspace.resolve(TRACKS_FILE);
        Files.deleteIfExists(tracksFile);
        manifestCodec.write(tracksFile, ReplayManifest.of(
                replayId.toString(),
                adapter.adapterId(),
                adapter.protocolVersion(),
                adapter.numbers(),
                adapter.payloadVersion(),
                artifacts.durationNanos(),
                artifacts.barriers(),
                artifacts.tracks().stream().map(TrackWriter.TrackArtifacts::spec).toList(),
                indexes));
        Document.Builder seal = Document.builder()
                .put("version", VERSION)
                .put("reason", reason.name())
                .put("payloadBytes", artifacts.payloadBytes())
                .put("packetCount", artifacts.packetCount())
                .put("segmentCount", artifacts.segmentCount())
                .put("checkpointCount", artifacts.checkpointCount())
                .put("diagnostics", artifacts.diagnosticsFile().isPresent())
                .put("markers", ReplayMarkers.KEY.codec().encode(markers));
        AtomicFiles.write(workspace.resolve(SEAL_FILE), Json.encode(seal.build()));
    }

    /** Reads the seal of a workspace and the files it names. */
    static Seal read(Path workspace, ReplayIndexReader indexReader, ReplayManifestCodec manifestCodec)
            throws IOException, CorruptReplayArtifactException {
        Document seal = Json.parse(Files.readAllBytes(workspace.resolve(SEAL_FILE)), WHAT);
        if (seal.require("version", Codecs.INT) != VERSION) {
            throw new CorruptReplayArtifactException(WHAT + " has an unknown version");
        }
        ReplayCompletionReason reason = ReplayCompletionReason.valueOf(seal.require("reason", Codecs.STRING));
        ReplayManifest tracksManifest = manifestCodec.read(workspace.resolve(TRACKS_FILE));
        List<TrackWriter.TrackArtifacts> tracks = new ArrayList<>();
        for (var descriptor : tracksManifest.tracks()) {
            Path directory = workspace.resolve(descriptor.directory()).normalize();
            if (!directory.startsWith(workspace)) {
                throw new CorruptReplayArtifactException(WHAT + " names a track outside its workspace");
            }
            Path indexFile = directory.resolve("index.bin");
            String indexPath = descriptor.directory() + "/index.bin";
            ReplayManifest.ArtifactFile sealedIndex = tracksManifest.files().stream()
                    .filter(file -> file.path().equals(indexPath))
                    .findFirst()
                    .orElseThrow(() -> new CorruptReplayArtifactException(WHAT + " lacks an index"));
            if (!sealedIndex.equals(VERIFIER.describe(ReplayManifest.ArtifactType.INDEX, indexPath, indexFile))) {
                throw new CorruptReplayArtifactException(WHAT + " index changed after sealing");
            }
            ReplayIndex index = indexReader.read(indexFile);
            tracks.add(new TrackWriter.TrackArtifacts(
                    descriptor,
                    files(directory.resolve("segments")),
                    checkpoints(directory.resolve("checkpoints")),
                    index));
        }
        Optional<Path> diagnostics = seal.require("diagnostics", Codecs.BOOLEAN)
                ? Optional.of(workspace.resolve(RecordingDiagnostics.PATH))
                : Optional.empty();
        RecordingSegmentAppender.RecordingArtifacts artifacts = new RecordingSegmentAppender.RecordingArtifacts(
                workspace,
                tracks,
                tracksManifest.durationNanos(),
                tracksManifest.barriers(),
                seal.require("payloadBytes", Codecs.LONG),
                seal.require("packetCount", Codecs.LONG),
                seal.require("segmentCount", Codecs.LONG),
                seal.require("checkpointCount", Codecs.LONG),
                Optional.of(reason),
                diagnostics);
        List<Marker> markers = ReplayMarkers.KEY.codec().decode(seal.require("markers", Codecs.NODE));
        return new Seal(artifacts, reason, markers, RecordedWith.of(tracksManifest));
    }

    private static List<Path> files(Path directory) throws IOException {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.list(directory)) {
            return paths.sorted(Comparator.comparing(path -> path.getFileName().toString())).toList();
        }
    }

    private static Map<Integer, Path> checkpoints(Path directory) throws IOException {
        Map<Integer, Path> checkpoints = new TreeMap<>();
        for (Path file : files(directory)) {
            String name = file.getFileName().toString();
            try {
                checkpoints.put(Integer.parseInt(name.substring(0, name.indexOf('.'))), file);
            } catch (RuntimeException notACheckpoint) {
                throw new CorruptReplayArtifactException(WHAT + " has a foreign file " + name);
            }
        }
        return checkpoints;
    }
}
