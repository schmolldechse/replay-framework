package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnosticsCodec;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A replay on the local disk, in the layout of local storage:
 * {@code manifest.json}, {@code tracks/<id>/…} and feature files. A replay
 * in remote storage is fetched into such a directory first.
 */
public final class ReplayDirectory {

    private final Path root;
    private final ReplayManifest manifest;

    private ReplayDirectory(Path root, ReplayManifest manifest) {
        this.root = root;
        this.manifest = manifest;
    }

    /**
     * Opens a replay directory and reads its manifest.
     *
     * @param root the directory that holds {@code manifest.json}
     * @return the replay
     * @throws IOException when the manifest cannot be read
     * @throws CorruptReplayArtifactException when the manifest is invalid
     */
    public static ReplayDirectory open(Path root) throws IOException {
        Path normalized = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
        return new ReplayDirectory(normalized, new ReplayManifestCodec().read(normalized.resolve("manifest.json")));
    }

    /**
     * The directory of the replay.
     *
     * @return absolute, normalized directory
     */
    public Path root() {
        return root;
    }

    /**
     * The manifest of the replay.
     *
     * @return the manifest
     */
    public ReplayManifest manifest() {
        return manifest;
    }

    /**
     * The location of a manifest file on disk.
     *
     * @param file a file of the manifest
     * @return its path
     */
    public Path path(ReplayManifest.ArtifactFile file) {
        return root.resolve(file.path());
    }

    /**
     * Reads the recording diagnostics, when the replay has them.
     *
     * @return the diagnostics, or empty when the replay was recorded without them
     * @throws IOException when the listed file cannot be read
     */
    public Optional<RecordingDiagnostics> diagnostics() throws IOException {
        Optional<ReplayManifest.ArtifactFile> file = manifest.featureFiles(ReplayFeatures.DIAGNOSTICS).stream()
                .filter(candidate -> candidate.path().equals(RecordingDiagnostics.PATH))
                .findFirst();
        if (file.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new RecordingDiagnosticsCodec().read(path(file.get())));
    }

    /**
     * The segment files of a track, by ordinal.
     *
     * @param track a track of the manifest
     * @return its segments
     */
    public List<ArtifactRef> segments(TrackDescriptor track) {
        return refs(track, ReplayManifest.ArtifactType.SEGMENT);
    }

    /**
     * The checkpoint files of a track, by ordinal.
     *
     * @param track a track of the manifest
     * @return its checkpoints
     */
    public List<ArtifactRef> checkpoints(TrackDescriptor track) {
        return refs(track, ReplayManifest.ArtifactType.CHECKPOINT);
    }

    /**
     * The index file of a track; the manifest guarantees exactly one.
     *
     * @param track a track of the manifest
     * @return its index
     */
    public ReplayManifest.ArtifactFile index(TrackDescriptor track) {
        return manifest.files(track).stream()
                .filter(file -> file.type() == ReplayManifest.ArtifactType.INDEX)
                .findFirst()
                .orElseThrow();
    }

    /** Whether a file exists on disk. */
    boolean exists(ReplayManifest.ArtifactFile file) {
        return Files.isRegularFile(path(file));
    }

    private List<ArtifactRef> refs(TrackDescriptor track, ReplayManifest.ArtifactType type) {
        return manifest.files(track).stream()
                .filter(file -> file.type() == type)
                .map(ArtifactRef::of)
                .sorted(Comparator.comparingInt(ArtifactRef::ordinal))
                .toList();
    }

    /**
     * A segment or checkpoint file with the ordinal from its name
     * ({@code 00000003.segment} is ordinal 3); {@code -1} for a name
     * without a number.
     *
     * @param ordinal ordinal from the file name
     * @param file the manifest entry
     */
    public record ArtifactRef(int ordinal, ReplayManifest.ArtifactFile file) {

        static ArtifactRef of(ReplayManifest.ArtifactFile file) {
            String name = file.trackPath();
            name = name.substring(name.lastIndexOf('/') + 1);
            int dot = name.indexOf('.');
            try {
                return new ArtifactRef(Integer.parseInt(dot < 0 ? name : name.substring(0, dot)), file);
            } catch (NumberFormatException exception) {
                return new ArtifactRef(-1, file);
            }
        }
    }
}
