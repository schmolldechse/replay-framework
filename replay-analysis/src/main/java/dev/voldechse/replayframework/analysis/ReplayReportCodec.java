package dev.voldechse.replayframework.analysis;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Reads and writes {@code report.json}. Fields are written in record order
 * and {@code null} fields are left out; unknown fields are ignored on
 * reading, so a report of a newer framework stays readable.
 */
public final class ReplayReportCodec {

    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();

    /** Creates a stateless codec. */
    public ReplayReportCodec() {
    }

    /**
     * Encodes a report as compact UTF-8 JSON.
     *
     * @param report the report
     * @return UTF-8 JSON
     */
    public byte[] encode(ReplayReport report) {
        return gson.toJson(Objects.requireNonNull(report, "report")).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Decodes a report.
     *
     * @param json UTF-8 JSON
     * @return the report
     * @throws IOException when the JSON is not a report
     */
    public ReplayReport decode(byte[] json) throws IOException {
        try {
            ReplayReport report = gson.fromJson(new String(json, StandardCharsets.UTF_8), ReplayReport.class);
            if (report == null) {
                throw new IOException("report is empty");
            }
            return report;
        } catch (JsonParseException | IllegalArgumentException | NullPointerException exception) {
            throw new IOException("report is invalid", exception);
        }
    }

    /**
     * Writes a report to a file, replacing it.
     *
     * @param target the file
     * @param report the report
     * @throws IOException when the file cannot be written
     */
    public void write(Path target, ReplayReport report) throws IOException {
        Files.write(Objects.requireNonNull(target, "target"), encode(report));
    }

    /**
     * Reads a report from a file.
     *
     * @param source the file
     * @return the report
     * @throws IOException when the file cannot be read or is not a report
     */
    public ReplayReport read(Path source) throws IOException {
        return decode(Files.readAllBytes(Objects.requireNonNull(source, "source")));
    }
}
