package dev.voldechse.replayframework.format.diagnostics;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.internal.AtomicFiles;
import dev.voldechse.replayframework.format.internal.Json;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Reads and writes {@code diagnostics.json}.
 *
 * <p>Unknown fields are ignored and absent values read as {@code null} or
 * empty, except numbers of primitive type, which are required. So
 * a file of a newer framework stays readable as far as this framework knows
 * its fields. The schema number only tells a reader which fields to
 * expect; it never makes a file unreadable.</p>
 */
public final class RecordingDiagnosticsCodec {

    private static final String WHAT = "diagnostics";
    private static final Codec<RecordingDiagnostics> CODEC = RecordCodec.of(RecordingDiagnostics.class);

    /** Creates a stateless codec. */
    public RecordingDiagnosticsCodec() {
    }

    /**
     * Encodes the diagnostics as compact UTF-8 JSON.
     *
     * @param diagnostics the diagnostics
     * @return UTF-8 JSON
     */
    public byte[] encode(RecordingDiagnostics diagnostics) {
        return Json.encode(Objects.requireNonNull(diagnostics, "diagnostics"), CODEC);
    }

    /**
     * Decodes diagnostics.
     *
     * @param json UTF-8 JSON
     * @return the diagnostics
     * @throws CorruptReplayArtifactException when the JSON is not valid diagnostics
     */
    public RecordingDiagnostics decode(byte[] json) throws CorruptReplayArtifactException {
        return Json.decode(Json.parse(json, WHAT), CODEC, WHAT);
    }

    /**
     * Writes the diagnostics to a new file atomically.
     *
     * @param target the file; must not exist
     * @param diagnostics the diagnostics
     * @throws IOException when the file cannot be written
     */
    public void write(Path target, RecordingDiagnostics diagnostics) throws IOException {
        AtomicFiles.write(target, encode(diagnostics));
    }

    /**
     * Reads diagnostics from a file.
     *
     * @param source the file
     * @return the diagnostics
     * @throws IOException when the file cannot be read or is invalid
     */
    public RecordingDiagnostics read(Path source) throws IOException {
        return decode(Files.readAllBytes(Objects.requireNonNull(source, "source")));
    }
}
