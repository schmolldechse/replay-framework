package dev.voldechse.replayframework.core.report;

import dev.voldechse.replayframework.api.failure.FeatureUnavailableException;
import dev.voldechse.replayframework.core.failure.FailureTranslator;
import dev.voldechse.replayframework.analysis.ReplayAnalyzer;
import dev.voldechse.replayframework.analysis.ReplayDirectory;
import dev.voldechse.replayframework.analysis.ReplayReportCodec;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ReplayStorage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Builds the report of a stored replay: copies its files from storage into a
 * temporary directory, analyzes it there and deletes the copy. Files are
 * fetched one after another and only one report is built at a time, so a
 * report costs at most one replay of disk space and one analysis.
 */
public final class ReplayReportBuilder {

    private static final System.Logger LOGGER = System.getLogger(ReplayReportBuilder.class.getName());

    private final ReplayArtifactReader reader;
    private final ReplayStorage storage;
    private final ReplayManifestCodec manifests;
    private final Path workDirectory;
    private final String generator;
    private final Executor executor;
    private final ReplayRepository replays;
    private final AtomicBoolean busy = new AtomicBoolean();

    /**
     * Creates a builder.
     *
     * @param reader reads the manifest of a published replay
     * @param replays the replay catalog, which knows each replay's manifest digest
     * @param storage replay storage
     * @param manifests manifest codec
     * @param workDirectory private directory for the copies
     * @param generator name written into reports
     * @param executor executor for file work and the analysis
     */
    public ReplayReportBuilder(
            ReplayArtifactReader reader,
            ReplayRepository replays,
            ReplayStorage storage,
            ReplayManifestCodec manifests,
            Path workDirectory,
            String generator,
            Executor executor) {
        this.reader = Objects.requireNonNull(reader, "reader");
        this.replays = Objects.requireNonNull(replays, "replays");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.manifests = Objects.requireNonNull(manifests, "manifests");
        this.workDirectory = Objects.requireNonNull(workDirectory, "workDirectory").toAbsolutePath().normalize();
        this.generator = Objects.requireNonNull(generator, "generator");
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    /**
     * Builds a report.
     *
     * @param replayId a published replay
     * @return {@code report.json}
     */
    public CompletionStage<byte[]> build(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        if (!busy.compareAndSet(false, true)) {
            return CompletableFuture.failedFuture(
                    new FeatureUnavailableException("another replay report is being built"));
        }
        CompletionStage<byte[]> report;
        try {
            report = ReplayArtifactReader.catalogDigest(replays, replayId)
                    .thenCompose(digest -> reader.openVerified(replayId, digest))
                    .thenCompose(replay -> copyAndAnalyze(replayId, replay.manifest()));
        } catch (RuntimeException failure) {
            report = CompletableFuture.failedFuture(failure);
        }
        return FailureTranslator.translated(replayId, report).whenComplete((ignored, failure) -> busy.set(false));
    }

    private CompletionStage<byte[]> copyAndAnalyze(ReplayId replayId, ReplayManifest manifest) {
        return CompletableFuture.supplyAsync(() -> prepare(manifest), executor).thenCompose(copy -> {
            CompletionStage<Void> fetched = CompletableFuture.completedFuture(null);
            for (ReplayManifest.ArtifactFile file : manifest.files()) {
                fetched = fetched.thenComposeAsync(ignored -> fetch(replayId, file, copy), executor);
            }
            return fetched.thenApplyAsync(ignored -> analyze(copy), executor)
                    .whenCompleteAsync((ignored, failure) -> delete(copy), executor);
        });
    }

    /** A file that storage does not have stays missing, and the report says so. */
    private CompletionStage<Void> fetch(ReplayId replayId, ReplayManifest.ArtifactFile file, Path copy) {
        ArtifactKey key = ArtifactKey.of(file.path());
        return storage.exists(replayId, key).thenCompose(exists -> {
            if (!exists) {
                return CompletableFuture.completedFuture(null);
            }
            Path target = copy.resolve(file.path());
            createParent(target);
            return storage.fetch(replayId, key, Optional.empty(), target).thenAccept(ignored -> {
            });
        });
    }

    private Path prepare(ReplayManifest manifest) {
        try {
            Files.createDirectories(workDirectory);
            Path copy = Files.createTempDirectory(workDirectory, "report-");
            manifests.write(copy.resolve("manifest.json"), manifest);
            return copy;
        } catch (IOException exception) {
            throw new UncheckedIOException("the report workspace cannot be prepared", exception);
        }
    }

    private byte[] analyze(Path copy) {
        try {
            return new ReplayReportCodec().encode(
                    new ReplayAnalyzer(generator, ReplayAnalyzer.DEFAULT_BUCKET).analyze(ReplayDirectory.open(copy)));
        } catch (IOException exception) {
            throw new UncheckedIOException("the replay cannot be analyzed", exception);
        }
    }

    private static void createParent(Path target) {
        try {
            Files.createDirectories(target.getParent());
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static void delete(Path directory) {
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path visited, IOException failure) throws IOException {
                    Files.delete(visited);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException exception) {
            // The report was asked for; a leftover copy must not fail it.
            LOGGER.log(System.Logger.Level.WARNING, "could not delete the report workspace " + directory, exception);
        }
    }
}
