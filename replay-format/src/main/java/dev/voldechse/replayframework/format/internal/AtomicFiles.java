package dev.voldechse.replayframework.format.internal;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

/**
 * Publishes artifact files so that a reader sees either nothing or the
 * complete file: the content is written to a temporary file next to the
 * target, forced to disk and moved into place without replacing anything.
 *
 * <p>Not API: the package is internal to the replay format.</p>
 */
public final class AtomicFiles {

    private AtomicFiles() {
    }

    /** Writes the content of a file to a stream. */
    @FunctionalInterface
    public interface Content {
        /** Writes the content. */
        void writeTo(OutputStream output) throws IOException;
    }

    /**
     * Checks that a target does not exist yet and creates its directory.
     *
     * @return the absolute, normalized target
     * @throws FileAlreadyExistsException when the target exists
     */
    public static Path prepare(Path target) throws IOException {
        Path normalized = Objects.requireNonNull(target, "target").toAbsolutePath().normalize();
        requireAbsent(normalized);
        Path parent = normalized.getParent();
        if (parent == null) {
            throw new IllegalArgumentException("target must have a parent directory");
        }
        Files.createDirectories(parent);
        return normalized;
    }

    /** Creates a temporary file next to a prepared target. */
    public static Path temporary(Path preparedTarget, String suffix) throws IOException {
        return Files.createTempFile(preparedTarget.getParent(), ".replay-", suffix + ".part");
    }

    /**
     * Writes a new file atomically.
     *
     * @param target the final path; must not exist
     * @param content writes the file content
     */
    public static void write(Path target, Content content) throws IOException {
        Objects.requireNonNull(content, "content");
        Path prepared = prepare(target);
        Path temporary = temporary(prepared, "");
        try {
            try (OutputStream output = new BufferedOutputStream(Files.newOutputStream(
                    temporary, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING))) {
                content.writeTo(output);
            }
            publish(temporary, prepared);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /** Writes a new file atomically from bytes. */
    public static void write(Path target, byte[] bytes) throws IOException {
        Objects.requireNonNull(bytes, "bytes");
        write(target, output -> output.write(bytes));
    }

    /**
     * Forces a finished temporary file to disk and moves it to its target.
     *
     * @throws FileAlreadyExistsException when the target appeared meanwhile
     */
    public static void publish(Path temporary, Path target) throws IOException {
        try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
        requireAbsent(target);
        try {
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporary, target);
        }
    }

    /** Deletes a temporary file after a failure and keeps the failure primary. */
    public static void deleteAfterFailure(Exception failure, Path temporary) {
        if (temporary == null) {
            return;
        }
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException cleanup) {
            failure.addSuppressed(cleanup);
        }
    }

    private static void requireAbsent(Path target) throws FileAlreadyExistsException {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException(target.toString());
        }
    }
}
