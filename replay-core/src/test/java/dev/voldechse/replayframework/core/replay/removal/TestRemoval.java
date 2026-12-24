package dev.voldechse.replayframework.core.replay.removal;

import dev.voldechse.replayframework.core.artifact.ReplayStores;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

/** The removal of a server that keeps nothing of replays, for tests about something else. */
public final class TestRemoval {

    private TestRemoval() {
    }

    public static ReplayRemoval of(ReplayRepository catalog, ReplayStores stores) {
        return new ReplayRemoval(
                catalog, stores,
                new LocalReplays(
                        List.of(), replay -> catalog.find(replay).map(ReplayRepository.ReplayRow::status),
                        Clock.systemUTC(), Duration.ZERO),
                event -> {
                },
                Clock.systemUTC());
    }
}
