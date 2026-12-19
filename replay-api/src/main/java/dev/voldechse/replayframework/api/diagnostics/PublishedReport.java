package dev.voldechse.replayframework.api.diagnostics;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.net.URI;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Where a published report went. A report is either in the report store,
 * and {@link #link()} opens it, or in a file that the viewer opens with
 * {@link #key()}.
 *
 * @param kind what the report describes
 * @param replayId the replay it is about
 * @param location where it is stored, without the key: the store's ID or the
 *                 file path. Safe to log.
 * @param key the key that decrypts it. Secret: whoever has it and the report
 *            reads it, so it must not be logged.
 * @param link with a report in the store, the viewer link that opens it,
 *             which contains the key; with a file, the viewer's address when
 *             one is configured
 * @param file the report file; empty for a report in the store
 * @param uploadFailure why the upload failed, when the report was written to
 *                      a file instead
 */
public record PublishedReport(
        Kind kind,
        ReplayId replayId,
        String location,
        String key,
        Optional<URI> link,
        Optional<Path> file,
        Optional<String> uploadFailure) {

    /** Validates the parts. */
    public PublishedReport {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(link, "link");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(uploadFailure, "uploadFailure");
    }

    /** Leaves out the key and the link that carries it. */
    @Override
    public String toString() {
        return "PublishedReport[" + kind + " of " + replayId + " at " + location + "]";
    }

    /** What a report describes. */
    public enum Kind {
        /** A stored replay. */
        REPLAY,
        /** A playback session. */
        SESSION
    }
}
