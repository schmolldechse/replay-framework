package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Analyzes a stored replay into a {@link ReplayReport}.
 *
 * <p>Every file is checked by size and SHA-256, and every artifact is
 * decoded exactly once: the same pass measures the segments, counts packet
 * types and density, and checks the index and the checkpoints. One segment
 * is in memory at a time.</p>
 *
 * <p>Damage never stops the analysis: an artifact that cannot be read
 * becomes a finding of the verification, and the rest is still measured.</p>
 */
public final class ReplayAnalyzer {

    /** Density buckets of one second: fine enough for bursts, few enough for long replays. */
    public static final Duration DEFAULT_BUCKET = Duration.ofSeconds(1);

    private final String generator;
    private final long bucketNanos;

    /**
     * Creates an analyzer.
     *
     * @param generator what produces the reports, with its version
     * @param bucket length of a density bucket
     */
    public ReplayAnalyzer(String generator, Duration bucket) {
        this.generator = Objects.requireNonNull(generator, "generator");
        this.bucketNanos = Objects.requireNonNull(bucket, "bucket").toNanos();
        if (bucketNanos <= 0) {
            throw new IllegalArgumentException("bucket must be positive");
        }
    }

    /**
     * Analyzes a replay.
     *
     * @param replay the replay directory
     * @return the report
     * @throws IOException when the replay directory cannot be listed
     */
    public ReplayReport analyze(ReplayDirectory replay) throws IOException {
        Objects.requireNonNull(replay, "replay");
        ReplayManifest manifest = replay.manifest();
        Findings findings = new Findings(replay.root());
        Integrity.checkFiles(replay, findings);

        Optional<RecordingDiagnostics> diagnostics = Optional.empty();
        try {
            diagnostics = replay.diagnostics();
        } catch (IOException exception) {
            findings.error(RecordingDiagnostics.PATH, "cannot be read: " + exception.getMessage());
        }
        PacketNames names = PacketNames.of(diagnostics);
        TrackLabels labels = TrackLabels.of(manifest.tracks());

        List<ReplayReport.TrackReport> tracks = new ArrayList<>();
        Map<Integer, Integer> barrierCounts = new LinkedHashMap<>();
        TrackAnalysis.Totals totals = new TrackAnalysis.Totals();
        for (TrackDescriptor track : manifest.tracks()) {
            TrackAnalysis analysis = new TrackAnalysis(
                    replay, track, labels.label(track.id()), names, bucketNanos, findings, totals);
            tracks.add(analysis.run());
            if (analysis.barriers() >= 0) {
                barrierCounts.put(track.id(), analysis.barriers());
            }
        }
        if (barrierCounts.values().stream().distinct().count() > 1) {
            findings.error("manifest.json", "tracks have different barrier counts: " + barrierCounts);
        }

        return new ReplayReport(
                ReplayReport.SCHEMA,
                generator,
                new ReplayReport.Replay(
                        manifest.replayId(),
                        manifest.format(),
                        manifest.durationNanos(),
                        List.copyOf(manifest.requiredFeatures()),
                        List.copyOf(manifest.optionalFeatures()),
                        manifest.files().size(),
                        manifest.files().stream().mapToLong(ReplayManifest.ArtifactFile::sizeBytes).sum()),
                new ReplayReport.Requirements(
                        ReplayFormatVersions.Artifact.MANIFEST.readable(manifest.format()),
                        List.copyOf(ReplayFeatures.unknownRequired(manifest)),
                        manifest.adapterId(),
                        manifest.protocolVersion(),
                        manifest.payloadVersion(),
                        manifest.registryFingerprint()),
                diagnostics.map(labels::apply).orElse(null),
                bucketNanos,
                tracks,
                new ReplayReport.Verification(
                        manifest.files().size(), totals.segments, totals.checkpoints, totals.anchors,
                        findings.list()));
    }

    /** Collects the findings of the integrity check. */
    static final class Findings {
        private final List<ReplayReport.Finding> findings = new ArrayList<>();
        private final String root;

        Findings(Path root) {
            this.root = root.toString();
        }

        void error(String path, String message) {
            add(ReplayReport.Severity.ERROR, path, message);
        }

        void warning(String path, String message) {
            add(ReplayReport.Severity.WARNING, path, message);
        }

        /**
         * File system errors name the absolute path, which tells where the
         * server runs and often who runs it; the report keeps the part
         * inside the replay.
         */
        private void add(ReplayReport.Severity severity, String path, String message) {
            String relative = message.replace(root + File.separator, "").replace(root, ".");
            findings.add(new ReplayReport.Finding(severity, path, relative));
        }

        List<ReplayReport.Finding> list() {
            return List.copyOf(findings);
        }
    }
}
