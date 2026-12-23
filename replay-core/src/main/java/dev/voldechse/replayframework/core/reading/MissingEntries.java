package dev.voldechse.replayframework.core.reading;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** What one opened replay referred to so far and this server lacks. The log names each entry once. */
final class MissingEntries implements Consumer<MissingEntry> {

    private static final System.Logger LOGGER = System.getLogger(MissingEntries.class.getName());

    private final ReplayId replay;
    private final Set<MissingEntry> entries = ConcurrentHashMap.newKeySet();

    MissingEntries(ReplayId replay) {
        this.replay = Objects.requireNonNull(replay, "replay");
    }

    @Override
    public void accept(MissingEntry entry) {
        if (entries.add(Objects.requireNonNull(entry, "entry"))) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "replay {0} was recorded with {1}, which this server does not have; it is shown without it",
                    replay, entry);
        }
    }

    Set<MissingEntry> soFar() {
        return Set.copyOf(entries);
    }
}
