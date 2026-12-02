package dev.voldechse.replayframework.core.report;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Writes the session report: the snapshot and metrics of a playback session
 * at one moment. Durations are nanoseconds; absent values are left out. The
 * schema is {@code session-report.schema.json} in {@code replay-analysis}.
 */
public final class SessionReportCodec {

    /** Schema of the document. */
    public static final int SCHEMA = 1;

    private final Gson gson = new GsonBuilder()
            .disableHtmlEscaping()
            .registerTypeAdapter(Duration.class,
                    (JsonSerializer<Duration>) (duration, type, context) -> new JsonPrimitive(duration.toNanos()))
            .registerTypeAdapter(Optional.class,
                    (JsonSerializer<Optional<?>>) (optional, type, context) ->
                            optional.map(context::serialize).orElse(null))
            .create();

    private final Clock clock;

    /**
     * Creates a codec.
     *
     * @param clock time of capture
     */
    public SessionReportCodec(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Captures a session.
     *
     * @param session an open session
     * @return UTF-8 JSON
     */
    public byte[] encode(PlaybackSession session) {
        Objects.requireNonNull(session, "session");
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("schema", SCHEMA);
        document.put("capturedAt", clock.instant().toString());
        document.put("session", session.id().value().toString());
        document.put("replay", session.replayId().value().toString());
        document.put("snapshot", session.snapshot());
        document.put("metrics", session.metrics());
        return gson.toJson(document).getBytes(StandardCharsets.UTF_8);
    }
}
