package dev.voldechse.replayframework.core.replay.removal;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Everything this server keeps of replays, under one rule: it goes with the
 * replay. A replay deleted on this server is {@linkplain #drop dropped} at
 * once; {@link #sweep} finds those another server deleted.
 */
public final class LocalReplays {
    private static final System.Logger LOGGER = System.getLogger(LocalReplays.class.getName());

    private final List<LocalReplayData> kept;
    private final Function<ReplayId, Optional<RecordingStatus>> status;
    private final Clock clock;
    private final Duration grace;
    /** Since when the catalog is seen not to know a replay. Guarded by this. */
    private final Map<ReplayId, Instant> unknownSince = new HashMap<>();
    /** The replays whose data was reported to stay. Guarded by this. */
    private final Set<ReplayId> reported = new HashSet<>();

    /**
     * @param kept everything that is kept
     * @param status the catalog status of a replay; empty when the catalog does not know it
     * @param clock measures the grace
     * @param grace how long the catalog must not know a replay before its data goes, so that a
     *              server started with the wrong database can be stopped again
     */
    public LocalReplays(
            List<LocalReplayData> kept,
            Function<ReplayId, Optional<RecordingStatus>> status,
            Clock clock,
            Duration grace) {
        this.kept = List.copyOf(kept);
        this.status = Objects.requireNonNull(status, "status");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.grace = Objects.requireNonNull(grace, "grace");
    }

    /** Removes what is kept of a deleted replay. What cannot be removed now is found by a sweep. */
    void drop(ReplayId replay) {
        kept.forEach(data -> drop(data, replay));
    }

    private static void drop(LocalReplayData data, ReplayId replay) {
        try {
            data.drop(replay);
        } catch (RuntimeException failure) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "could not remove what is kept of the deleted replay " + replay + ", trying again later", failure);
        }
    }

    /**
     * Removes what is kept of replays that are being deleted or that the
     * catalog has not known for the grace. A replay the catalog cannot be
     * asked about is left alone.
     */
    synchronized void sweep() {
        Set<ReplayId> replays = new LinkedHashSet<>();
        for (LocalReplayData data : kept) {
            try {
                replays.addAll(data.replays());
            } catch (RuntimeException unreadable) {
                LOGGER.log(System.Logger.Level.WARNING, "could not list what is kept of replays", unreadable);
            }
        }
        unknownSince.keySet().retainAll(replays);
        for (ReplayId replay : replays) {
            Optional<RecordingStatus> known;
            try {
                known = status.apply(replay);
            } catch (RuntimeException unavailable) {
                continue;
            }
            if (known.isEmpty()) {
                forget(replay);
                continue;
            }
            unknownSince.remove(replay);
            if (known.get() == RecordingStatus.DELETING) {
                drop(replay);
            }
        }
    }

    private void forget(ReplayId replay) {
        Instant now = clock.instant();
        if (now.isBefore(unknownSince.computeIfAbsent(replay, first -> now).plus(grace))) {
            return;
        }
        for (LocalReplayData data : kept) {
            Optional<String> reason = data.reasonToKeep(replay);
            if (reason.isEmpty()) {
                drop(data, replay);
            } else if (reported.add(replay)) {
                LOGGER.log(System.Logger.Level.WARNING, reason.get());
            }
        }
    }
}
