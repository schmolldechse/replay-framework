package dev.voldechse.replayframework.format.diagnostics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

/**
 * Reads and writes {@code diagnostics.json}.
 *
 * <p>Unknown fields are ignored and absent values read as {@code null}, so
 * a file of a newer framework stays readable as far as this framework knows
 * its fields.</p>
 */
public final class RecordingDiagnosticsCodec {

    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();

    /** Encodes the diagnostics as compact UTF-8 JSON. */
    public byte[] encode(RecordingDiagnostics diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        return gson.toJson(diagnostics).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Decodes diagnostics.
     *
     * @param json UTF-8 JSON
     * @return the diagnostics
     * @throws CorruptReplayArtifactException when the JSON is not valid diagnostics
     */
    public RecordingDiagnostics decode(byte[] json) throws CorruptReplayArtifactException {
        Objects.requireNonNull(json, "json");
        try {
            RecordingDiagnostics diagnostics = gson.fromJson(
                    new String(json, StandardCharsets.UTF_8), RecordingDiagnostics.class);
            if (diagnostics == null) {
                throw new CorruptReplayArtifactException("diagnostics are empty");
            }
            return diagnostics;
        } catch (JsonParseException | IllegalArgumentException | NullPointerException exception) {
            throw new CorruptReplayArtifactException("diagnostics are invalid", exception);
        }
    }

    /** Writes the diagnostics to a new file. */
    public void write(Path target, RecordingDiagnostics diagnostics) throws IOException {
        Objects.requireNonNull(target, "target");
        Files.write(target, encode(diagnostics), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    /** Reads diagnostics from a file. */
    public RecordingDiagnostics read(Path source) throws IOException {
        return decode(Files.readAllBytes(Objects.requireNonNull(source, "source")));
    }
}
