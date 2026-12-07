package dev.voldechse.replayframework.core.report;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.NumberNode;
import dev.voldechse.replayframework.api.playback.PlaybackMetrics;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

/**
 * Writes the session report: the snapshot and metrics of a playback session
 * at one moment. Durations are nanoseconds; absent values are left out. The
 * schema is {@code session-report.schema.json} in {@code replay-analysis}.
 */
public final class SessionReportCodec {

    /** Schema of the document. */
    public static final int SCHEMA = 1;

    /** A duration as a whole number of nanoseconds. */
    static final Codec<Duration> NANOS = Codec.of("nanoseconds",
            duration -> NumberNode.of(duration.toNanos()),
            node -> Duration.ofNanos(Codecs.LONG.decode(node)));

    private static final Codec<PlaybackSnapshot> SNAPSHOT =
            RecordCodec.builder(PlaybackSnapshot.class).codec(Duration.class, NANOS).build();
    private static final Codec<PlaybackMetrics> METRICS =
            RecordCodec.builder(PlaybackMetrics.class).codec(Duration.class, NANOS).build();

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
        Document document = Document.builder()
                .put("schema", SCHEMA)
                .put("capturedAt", clock.instant().toString())
                .put("session", session.id().value().toString())
                .put("replay", session.replayId().value().toString())
                .put("snapshot", SNAPSHOT.encode(session.snapshot()))
                .put("metrics", METRICS.encode(session.metrics()))
                .build();
        return JsonFormat.standard().write(document, Style.COMPACT).getBytes(StandardCharsets.UTF_8);
    }
}
