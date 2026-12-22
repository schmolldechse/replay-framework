package dev.voldechse.replayframework.core.report;

import dev.voldechse.replayframework.api.diagnostics.PublishedReport;
import dev.voldechse.replayframework.api.id.ReplayId;
import java.io.IOException;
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

/**
 * Encrypts a report and puts it where it can be opened: into the report
 * store when one is configured, otherwise into a file. A failed upload falls
 * back to the file, so a report is not lost to an unreachable store.
 *
 * <p>Publishing blocks and runs on a virtual thread.</p>
 */
public final class ReportPublisher implements AutoCloseable {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT).withZone(ZoneOffset.UTC);

    private final ReportEnvelope envelope = new ReportEnvelope();
    private final Path directory;
    private final Optional<ReportStore.Linked> store;
    private final Optional<URI> viewer;
    private final Clock clock;

    /**
     * Creates a publisher.
     *
     * @param directory where report files are written
     * @param store the report store; empty to write files only
     * @param viewer address of the viewer, shown with report files; may be empty
     * @param clock time in the file names
     */
    public ReportPublisher(
            Path directory,
            Optional<ReportStore.Linked> store,
            Optional<URI> viewer,
            Clock clock) {
        this.directory = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
        this.store = Objects.requireNonNull(store, "store");
        this.viewer = Objects.requireNonNull(viewer, "viewer");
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
    public PublishedReport publish(PublishedReport.Kind kind, ReplayId replayId, byte[] report) throws IOException {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(replayId, "replayId");
        ReportEnvelope.Sealed sealed = envelope.seal(Objects.requireNonNull(report, "report"));
        if (store.isEmpty()) {
            return write(kind, replayId, sealed, Optional.empty());
        }
        try {
            String id = store.get().store().upload(sealed.bytes());
            return new PublishedReport(kind, replayId, id, sealed.key(),
                    Optional.of(store.get().link(id, sealed.key())), Optional.empty(), Optional.empty());
        } catch (IOException | RuntimeException failure) {
            return write(kind, replayId, sealed, Optional.of(reason(failure)));
        }
    }

    private PublishedReport write(
            PublishedReport.Kind kind, ReplayId replayId, ReportEnvelope.Sealed sealed, Optional<String> failure)
            throws IOException {
        String name = "%s-%s-%s-%s.replayreport".formatted(
                kind.name().toLowerCase(Locale.ROOT), replayId.value(), STAMP.format(clock.instant()),
                UUID.randomUUID().toString().substring(0, 8));
        Path file = directory.resolve(name);
        Files.createDirectories(directory);
        Files.write(file, sealed.bytes());
        return new PublishedReport(kind, replayId, file.toString(), sealed.key(), viewer, Optional.of(file), failure);
    }

    private static String reason(Throwable failure) {
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    @Override
    public void close() {
        store.ifPresent(linked -> linked.store().close());
    }
}
