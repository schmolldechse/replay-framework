package dev.voldechse.replayframework.core.report;

import dev.voldechse.replayframework.api.diagnostics.PublishedReport;
import dev.voldechse.replayframework.api.id.ReplayId;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;

/**
 * Encrypts a report and puts it where it can be opened: into the report
 * store when one is configured, otherwise into a file. A failed upload falls
 * back to the file, so a report is not lost to an unreachable store.
 */
public final class ReportPublisher implements AutoCloseable {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT).withZone(ZoneOffset.UTC);

    private final ReportEnvelope envelope = new ReportEnvelope();
    private final Path directory;
    private final Optional<ReportStore.Linked> store;
    private final Optional<URI> viewer;
    private final Executor executor;
    private final Clock clock;

    /**
     * Creates a publisher.
     *
     * @param directory where report files are written
     * @param store the report store; empty to write files only
     * @param viewer address of the viewer, shown with report files; may be empty
     * @param executor executor for encryption and file work
     * @param clock time in the file names
     */
    public ReportPublisher(
            Path directory,
            Optional<ReportStore.Linked> store,
            Optional<URI> viewer,
            Executor executor,
            Clock clock) {
        this.directory = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
        this.store = Objects.requireNonNull(store, "store");
        this.viewer = Objects.requireNonNull(viewer, "viewer");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Publishes a report.
     *
     * @param kind what the report describes
     * @param replayId the replay it is about
     * @param report report JSON
     * @return where it went
     */
    public CompletionStage<PublishedReport> publish(PublishedReport.Kind kind, ReplayId replayId, byte[] report) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(report, "report");
        return CompletableFuture.supplyAsync(() -> envelope.seal(report), executor)
                .thenCompose(sealed -> store.isPresent()
                        ? upload(store.get(), kind, replayId, sealed)
                        : CompletableFuture.supplyAsync(
                                () -> write(kind, replayId, sealed, Optional.empty()), executor));
    }

    private CompletionStage<PublishedReport> upload(
            ReportStore.Linked linked, PublishedReport.Kind kind, ReplayId replayId, ReportEnvelope.Sealed sealed) {
        CompletionStage<String> upload;
        try {
            upload = linked.store().upload(sealed.bytes());
        } catch (RuntimeException failure) {
            upload = CompletableFuture.failedFuture(failure);
        }
        return upload.handleAsync((id, failure) -> failure == null
                ? new PublishedReport(kind, replayId, id, sealed.key(),
                        Optional.of(linked.link(id, sealed.key())), Optional.empty(), Optional.empty())
                : write(kind, replayId, sealed, Optional.of(reason(failure))), executor);
    }

    private PublishedReport write(
            PublishedReport.Kind kind, ReplayId replayId, ReportEnvelope.Sealed sealed, Optional<String> failure) {
        String name = "%s-%s-%s-%s.replayreport".formatted(
                kind.name().toLowerCase(Locale.ROOT), replayId.value(), STAMP.format(clock.instant()),
                UUID.randomUUID().toString().substring(0, 8));
        Path file = directory.resolve(name);
        try {
            Files.createDirectories(directory);
            Files.write(file, sealed.bytes());
        } catch (IOException exception) {
            throw new UncheckedIOException("the report file cannot be written", exception);
        }
        return new PublishedReport(kind, replayId, file.toString(), sealed.key(), viewer, Optional.of(file), failure);
    }

    private static String reason(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause()
                : failure;
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }

    @Override
    public void close() {
        store.ifPresent(linked -> linked.store().close());
    }
}
