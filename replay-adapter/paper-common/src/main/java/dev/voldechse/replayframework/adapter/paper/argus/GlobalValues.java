package dev.voldechse.replayframework.adapter.paper.argus;

import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The global values of one watch: values that belong to no world, such as the
 * player list and the recorded scoreboard. It reads only server values and
 * publishes only to the global scene track.
 */
final class GlobalValues {

    private final UUID observationId;
    private final GlobalSceneSink sink;
    private final List<WatchValue<?>> values;
    private final WatchValueSource source;

    GlobalValues(
            ArgusPlatform platform,
            GlobalSceneSink sink,
            UUID observationId,
            Supplier<RecordingScope> coverage,
            ScoreboardSource scoreboard) {
        Objects.requireNonNull(platform, "platform");
        this.observationId = Objects.requireNonNull(observationId, "observationId");
        this.sink = Objects.requireNonNull(sink, "sink");
        this.values = List.copyOf(Objects.requireNonNull(
                platform.serverValues(coverage, scoreboard), "serverValues"));
        this.source = new WatchValueSource(values);
    }

    /** Samples the global values and publishes their changes to the global track. */
    void tick() {
        source.sample().forEach(packet -> sink.publish(observationId, packet));
    }
}
