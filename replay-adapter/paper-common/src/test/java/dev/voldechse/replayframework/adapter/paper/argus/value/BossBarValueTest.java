package dev.voldechse.replayframework.adapter.paper.argus.value;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BossBarValueTest {

    private final FakeBar arena = new FakeBar("arena");
    private final List<FakeBar> bars = new ArrayList<>(List.of(arena));
    private final Value value = new Value();
    private final WatchValueSource source = new WatchValueSource(List.of(value));

    @Test
    void addsUpdatesAndRemovesABarAsItEntersChangesAndLeaves() {
        assertEquals(List.of("add arena"), source.sample());
        assertEquals(List.of(), source.sample());

        arena.progress = 0.5f;
        arena.title = "arena, round 2";
        assertEquals(List.of("progress arena", "name arena"), source.sample());

        arena.covered = false;
        assertEquals(List.of("remove " + arena.id), source.sample());
        assertEquals(List.of(), value.current());
    }

    @Test
    void aCheckpointHoldsTheBarsOfTheScene() {
        FakeBar other = new FakeBar("other arena");
        other.covered = false;
        bars.add(other);

        assertEquals(List.of("add arena"), value.current());
    }

    @Test
    void removesItsBarsWhenTheWorldLeavesTheWatch() {
        source.sample();

        assertEquals(List.of("remove " + arena.id), source.leave());
        assertEquals(List.of(), source.leave());
    }

    private static final class FakeBar {
        private final UUID id = UUID.randomUUID();
        private String title;
        private float progress = 1.0f;
        private boolean covered = true;

        private FakeBar(String title) {
            this.title = title;
        }
    }

    private final class Value extends BossBarValue<FakeBar> {
        @Override
        protected List<FakeBar> bars() {
            return bars;
        }

        @Override
        protected Optional<BossBarValue.Bar<FakeBar>> look(FakeBar bar) {
            return bar.covered
                    ? Optional.of(new BossBarValue.Bar<>(bar, bar.title, bar.progress, List.of(), List.of()))
                    : Optional.empty();
        }

        @Override
        protected UUID id(FakeBar bar) {
            return bar.id;
        }

        @Override
        protected Object add(FakeBar bar) {
            return "add " + bar.title;
        }

        @Override
        protected Object remove(UUID id) {
            return "remove " + id;
        }

        @Override
        protected Object progress(FakeBar bar) {
            return "progress arena";
        }

        @Override
        protected Object name(FakeBar bar) {
            return "name arena";
        }

        @Override
        protected Object style(FakeBar bar) {
            return "style";
        }

        @Override
        protected Object flags(FakeBar bar) {
            return "flags";
        }
    }
}
