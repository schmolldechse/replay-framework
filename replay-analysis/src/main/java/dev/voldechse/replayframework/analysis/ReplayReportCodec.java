package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.node.NullNode;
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

    private static final Codec<ReplayReport> CODEC = RecordCodec.of(ReplayReport.class);
    private static final JsonFormat JSON = JsonFormat.standard();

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
        Node document = CODEC.encode(Objects.requireNonNull(report, "report"));
        return JSON.write(document, Style.COMPACT).getBytes(StandardCharsets.UTF_8);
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
            Node document = JSON.read(new String(json, StandardCharsets.UTF_8));
            if (document instanceof NullNode) {
                throw new IOException("report is empty");
            }
            return CODEC.decode(document);
        } catch (DocumentException | IllegalArgumentException | NullPointerException exception) {
            throw new IOException("report is invalid: " + exception.getMessage(), exception);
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
