package dev.voldechse.replayframework.core.replay.removal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** What a server keeps of a replay goes with it, and only then. */
class LocalReplaysTest {
    private static final Duration GRACE = Duration.ofHours(1);

    private final ReplayId replay = ReplayId.random();
    private final Map<ReplayId, RecordingStatus> catalog = new HashMap<>();
    private final Kept cache = new Kept();
    private final Kept reports = new Kept();
    private Instant now = Instant.parse("2026-12-22T20:00:00Z");
    private boolean catalogAway;
    private final LocalReplays local = new LocalReplays(
            List.of(cache, reports), this::status, clock(), GRACE);

    @Test
    void keepsWhatBelongsToAReplayTheCatalogKnows() {
        for (RecordingStatus status : RecordingStatus.values()) {
            if (status != RecordingStatus.DELETING) {
                ReplayId known = ReplayId.random();
                catalog.put(known, status);
                cache.replays.add(known);
            }
        }
        Set<ReplayId> before = Set.copyOf(cache.replays);

        local.sweep();
        now = now.plus(GRACE.multipliedBy(100));
        local.sweep();

        assertEquals(before, cache.replays);
    }

    @Test
    void dropsEverythingOfAReplayAnotherServerIsDeleting() {
        catalog.put(replay, RecordingStatus.DELETING);
        cache.replays.add(replay);
        reports.replays.add(replay);

        local.sweep();

        assertEquals(Set.of(), cache.replays);
        assertEquals(Set.of(), reports.replays);
    }

    @Test
    void dropsWhatTheCatalogHasNotKnownForTheGraceAndNotBefore() {
        cache.replays.add(replay);

        local.sweep();
        now = now.plus(GRACE).minusSeconds(1);
        local.sweep();
        assertEquals(Set.of(replay), cache.replays);

        now = now.plusSeconds(1);
        local.sweep();
        assertEquals(Set.of(), cache.replays);
    }

    @Test
    void theGraceBeginsAnewWhenTheCatalogKnowsTheReplayAgain() {
        cache.replays.add(replay);
        local.sweep();
        now = now.plus(GRACE);
        catalog.put(replay, RecordingStatus.AVAILABLE);
        local.sweep();
        catalog.remove(replay);

        local.sweep();

        assertEquals(Set.of(replay), cache.replays);
    }

    @Test
    void aCatalogThatDoesNotAnswerIsNoReasonToDropAnything() {
        cache.replays.add(replay);
        local.sweep();
        now = now.plus(GRACE);
        catalogAway = true;

        local.sweep();

        assertEquals(Set.of(replay), cache.replays);
    }

    @Test
    void whatExistsNowhereElseStaysUntilTheReplayIsDeleted() {
        reports.reason = Optional.of("the only copy");
        cache.replays.add(replay);
        reports.replays.add(replay);
        local.sweep();
        now = now.plus(GRACE);

        local.sweep();
        assertEquals(Set.of(), cache.replays);
        assertEquals(Set.of(replay), reports.replays);

        local.drop(replay);
        assertEquals(Set.of(), reports.replays);
    }

    @Test
    void whatCannotBeDroppedDoesNotKeepTheRestAndIsTriedAgain() {
        catalog.put(replay, RecordingStatus.DELETING);
        cache.replays.add(replay);
        reports.replays.add(replay);
        cache.failures = 1;

        local.sweep();
        assertEquals(Set.of(replay), cache.replays);
        assertEquals(Set.of(), reports.replays);

        local.sweep();
        assertEquals(Set.of(), cache.replays);
        assertEquals(List.of(replay, replay), cache.asked);
    }

    private Optional<RecordingStatus> status(ReplayId asked) {
        if (catalogAway) {
            throw new IllegalStateException("database is down");
        }
        return Optional.ofNullable(catalog.get(asked));
    }

    private Clock clock() {
        return new Clock() {
            private final InstantSource source = () -> now;

            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return source.instant();
            }
        };
    }

    private static final class Kept implements LocalReplayData {
        private final Set<ReplayId> replays = new LinkedHashSet<>();
        private final List<ReplayId> asked = new ArrayList<>();
        private Optional<String> reason = Optional.empty();
        private int failures;

        @Override
        public Collection<ReplayId> replays() {
            return List.copyOf(replays);
        }

        @Override
        public void drop(ReplayId replay) {
            asked.add(replay);
            if (failures-- > 0) {
                throw new IllegalStateException("in use");
            }
            replays.remove(replay);
        }

        @Override
        public Optional<String> reasonToKeep(ReplayId replay) {
            return reason;
        }
    }
}
