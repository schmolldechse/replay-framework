package dev.voldechse.replayframework.format.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class RecordingDiagnosticsCodecTest {

    /** The writer of diagnostics.json before the document kit. */
    private static final Gson BEFORE_THE_KIT = new GsonBuilder().disableHtmlEscaping().create();

    private final RecordingDiagnosticsCodec codec = new RecordingDiagnosticsCodec();

    @Test
    void writesTheBytesGsonWrote() throws Exception {
        RecordingDiagnostics diagnostics = diagnostics();

        byte[] written = codec.encode(diagnostics);

        assertEquals(BEFORE_THE_KIT.toJson(diagnostics), new String(written, StandardCharsets.UTF_8));
        assertEquals(diagnostics, codec.decode(written));
    }

    @Test
    void readsAbsentOptionalValuesAsNull() throws Exception {
        RecordingDiagnostics diagnostics = diagnostics();
        String json = BEFORE_THE_KIT.toJson(diagnostics)
                .replace("\"queueLimitBytes\":67108864,", "")
                .replace("\"msptMin\":0.05,", "")
                .replace(",\"capturedFromTraffic\":true", "");

        RecordingDiagnostics read = codec.decode(json.getBytes(StandardCharsets.UTF_8));

        assertNull(read.health().queueLimitBytes());
        assertNull(read.timeline().getFirst().msptMin());
        assertNull(read.packets().getFirst().capturedFromTraffic());
        assertEquals(diagnostics.packets().getFirst().id(), read.packets().getFirst().id());
        assertEquals(diagnostics.packets().getFirst().name(), read.packets().getFirst().name());
        assertEquals(diagnostics.packets().getFirst().disposition(), read.packets().getFirst().disposition());
    }

    private static RecordingDiagnostics diagnostics() {
        return new RecordingDiagnostics(
                RecordingDiagnostics.SCHEMA,
                new RecordingDiagnostics.Environment("1.0.0 <dev> \"x\" ü", "paper", 772,
                        "sha256:abc", 3, "1.21.11", "Paper", "25.0.1", "Windows 11"),
                new RecordingDiagnostics.Limits(16_777_216L, 60_000_000_000L, null, 1L << 40, null, null,
                        67_108_864L, 30_000_000_000L),
                List.of(new RecordingDiagnostics.PacketType(1, "minecraft:add_entity", "RECORDED", true)),
                List.of(new RecordingDiagnostics.TrackStatistics(0, "GLOBAL", "global", 1200, 98_304, 7, 2,
                        List.of(new RecordingDiagnostics.SegmentStatistics(0, 0, 50_000_000_000L, 1200, 98_304,
                                20_480, 1000, 7)),
                        List.of(new RecordingDiagnostics.PacketCount(1, 600, 49_152)))),
                new RecordingDiagnostics.Health(1_048_576, 67_108_864L, 3, 0),
                List.of(
                        new RecordingDiagnostics.Window(0, 1_000_000_000L, 20, 1024, 20,
                                0.05, 12.5, 49.999999, 1.0E-5, 12, 400, 3),
                        new RecordingDiagnostics.Window(1_000_000_000L, 2_000_000_000L, 0, 0, 20,
                                null, null, null, 1.0E10, null, null, null)));
    }
}
