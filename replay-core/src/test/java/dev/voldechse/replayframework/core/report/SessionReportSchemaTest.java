package dev.voldechse.replayframework.core.report;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.networknt.schema.InputFormat;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import dev.voldechse.replayframework.analysis.ReplayAnalyzer;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackMetrics;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SessionReportSchemaTest {

    private static final Class<?> SCHEMA_OWNER = ReplayAnalyzer.class;

    @Test
    void theSessionReportFitsTheSchema() throws Exception {
        Duration second = Duration.ofSeconds(1);
        PlaybackMetrics.Window window = new PlaybackMetrics.Window(1, second, second, second, second);
        PlaybackMetrics.Timing timing = new PlaybackMetrics.Timing(1, window, window);
        PlaybackMetrics metrics = new PlaybackMetrics(
                second,
                new PlaybackMetrics.Buffering(1, 0, second, second, Optional.of(second)),
                new PlaybackMetrics.Segments(1, 0, 0, 0, timing, timing, timing),
                new PlaybackMetrics.Buffer(1, 2, 3, 4),
                new PlaybackMetrics.Scheduler(1, 2.5, timing, second),
                new PlaybackMetrics.Outbound(0, 1),
                new PlaybackMetrics.Gc(1, second));
        PlaybackSnapshot snapshot = new PlaybackSnapshot(
                second, second.multipliedBy(2), PlaybackSpeed.NORMAL, PlaybackStatus.PLAYING, second, second);
        PlaybackSession session = (PlaybackSession) Proxy.newProxyInstance(
                PlaybackSession.class.getClassLoader(), new Class<?>[] {PlaybackSession.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "id" -> new PlaybackSessionId(new UUID(0, 1));
                    case "replayId" -> new ReplayId(new UUID(0, 2));
                    case "snapshot" -> snapshot;
                    case "metrics" -> metrics;
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        byte[] report = new SessionReportCodec(Clock.systemUTC()).encode(session);

        assertEquals(Set.of(), validate("session-report.schema.json", report));
    }

    /**
     * Validates against a schema of this module, made strict: a field the
     * schema does not name fails here, so a new field cannot be forgotten.
     * Readers of the schema stay lenient.
     */
    private static Set<ValidationMessage> validate(String schema, byte[] document) throws IOException {
        try (InputStream input = SCHEMA_OWNER.getResourceAsStream("/schema/" + schema)) {
            JsonObject root = JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            close(root);
            root.getAsJsonObject("definitions").entrySet().forEach(entry -> close(entry.getValue().getAsJsonObject()));
            root.remove("$id");
            return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7)
                    .getSchema(root.toString())
                    .validate(new String(document, StandardCharsets.UTF_8), InputFormat.JSON);
        }
    }

    private static void close(JsonObject definition) {
        if (definition.has("properties")) {
            definition.addProperty("additionalProperties", false);
        }
    }
}
