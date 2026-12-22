package dev.voldechse.replayframework.adapter.paper.argus.scene;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.paper.argus.platform.ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.argus.sink.GlobalSceneSink;
import dev.voldechse.replayframework.adapter.paper.argus.value.WatchValue;
import dev.voldechse.replayframework.adapter.paper.argus.value.WatchValueSource;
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
public final class GlobalValues {

    private final UUID observationId;
    private final GlobalSceneSink sink;
    private final List<WatchValue<?>> values;
    private final WatchValueSource source;

    public GlobalValues(
            ArgusPlatform platform,
            GlobalSceneSink sink,
            UUID observationId,
            Supplier<Coverage> coverage,
            ScoreboardSource scoreboard) {
        Objects.requireNonNull(platform, "platform");
        this.observationId = Objects.requireNonNull(observationId, "observationId");
        this.sink = Objects.requireNonNull(sink, "sink");
        this.values = List.copyOf(Objects.requireNonNull(
                platform.serverValues(coverage, scoreboard), "serverValues"));
        this.source = new WatchValueSource(values);
    }

    /** Samples the global values and publishes their changes to the global track. */
    public void tick() {
        source.sample().forEach(packet -> sink.publish(observationId, packet));
    }
}
