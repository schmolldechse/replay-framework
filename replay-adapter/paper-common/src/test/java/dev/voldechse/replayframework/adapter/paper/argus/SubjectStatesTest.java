package dev.voldechse.replayframework.adapter.paper.argus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class SubjectStatesTest {

    private static final UUID OBSERVATION = UUID.randomUUID();
    private static final CaptureSubject PLAYER =
            new CaptureSubject(TrackSubject.player(UUID.randomUUID()), "Alex");
    private static final CaptureSubject LLAMA =
            new CaptureSubject(TrackSubject.entity(UUID.randomUUID()), "minecraft:llama");
    private static final RecordingScope COVERAGE = RecordingScope.builder()
            .addRegion(new CuboidRegion(Key.key("minecraft:overworld"),
                    new BlockPosition(0, 0, 0), new BlockPosition(15, 15, 15)))
            .build();

    private final List<String> published = new ArrayList<>();
    /** What happened to the recording, in order: "+label" entered, "-label" left, "state" a packet. */
    private final List<String> events = new ArrayList<>();
    private List<SubjectSample> current = List.of();
    private static final java.util.concurrent.atomic.AtomicInteger signatureCalls =
            new java.util.concurrent.atomic.AtomicInteger();
    private int signatureCallsBeforeLlama;

    @Test
    void publishesTheCompleteStateFirstAndThenOnlyTheChanges() {
        SubjectStates states = new SubjectStates(services(), OBSERVATION);

        current = List.of(player("a"));
        states.tick(COVERAGE, changed -> false);
        current = List.of(player("a"));
        states.tick(COVERAGE, changed -> false);
        current = List.of(player("b"));
        states.tick(COVERAGE, changed -> false);

        assertEquals(List.of("Alex:a", "Alex:a->b"), published);
    }

    @Test
    void publishesASubjectCompletelyAgainWhenItReturns() {
        SubjectStates states = new SubjectStates(services(), OBSERVATION);

        current = List.of(player("a"));
        states.tick(COVERAGE, changed -> false);
        current = List.of();
        states.tick(COVERAGE, changed -> false);
        current = List.of(player("a"));
        states.tick(COVERAGE, changed -> false);

        assertEquals(List.of("Alex:a", "Alex:a"), published);
    }

    @Test
    void publishesThatASubjectEntersBeforeItsStateAndLeavesAfterIt() {
        SubjectStates states = new SubjectStates(services(), OBSERVATION);

        current = List.of(player("a"));
        states.tick(COVERAGE, changed -> false);
        assertEquals(java.util.Set.of(PLAYER.subject()), states.present());
        current = List.of(player("b"));
        states.tick(COVERAGE, changed -> false);
        current = List.of();
        states.tick(COVERAGE, changed -> false);

        assertEquals(List.of("+Alex", "Alex:a", "Alex:a->b", "-Alex"), events);
        assertEquals(java.util.Set.of(), states.present());
    }

    @Test
    void aSubjectThatReturnsEntersAgainWithItsCompleteState() {
        SubjectStates states = new SubjectStates(services(), OBSERVATION);

        current = List.of(player("a"));
        states.tick(COVERAGE, changed -> false);
        current = List.of();
        states.tick(COVERAGE, changed -> false);
        current = List.of(player("a"));
        states.tick(COVERAGE, changed -> false);

        assertEquals(List.of("+Alex", "Alex:a", "-Alex", "+Alex", "Alex:a"), events);
        assertEquals(java.util.Set.of(PLAYER.subject()), states.present());
    }

    @Test
    void anEntityLeavesInTheTickItIsNotFound() {
        SubjectStates states = new SubjectStates(services(), OBSERVATION);

        current = List.of(llama("1", true));
        states.tick(COVERAGE, changed -> false);
        assertEquals(java.util.Set.of(LLAMA.subject()), states.present());
        current = List.of();
        states.tick(COVERAGE, changed -> false);

        assertEquals(List.of("+minecraft:llama", "minecraft:llama:1", "-minecraft:llama"), events);
        assertEquals(java.util.Set.of(), states.present());
    }

    @Test
    void looksAtPlayersEveryTickAndAtEntitiesWhenTheServerChangedThem() {
        SubjectStates states = new SubjectStates(services(), OBSERVATION);

        current = List.of(player("a"), llama("1", true));
        states.tick(COVERAGE, changed -> false);
        signatureCallsBeforeLlama = signatureCalls.get();
        // The llama's inventory is not asked about while the server did not change it.
        current = List.of(player("b"), llama("2", false));
        states.tick(COVERAGE, changed -> false);
        assertEquals(List.of("Alex:a", "minecraft:llama:1", "Alex:a->b"), published);
        assertEquals(0, signatureCalls.get() - signatureCallsBeforeLlama);
        current = List.of(player("b"), llama("2", true));
        states.tick(COVERAGE, changed -> false);

        assertEquals(List.of("Alex:a", "minecraft:llama:1", "Alex:a->b", "minecraft:llama:1->2"), published);
    }

    @Test
    void anEntityStaysInTheRecordingWhileItIsSeenEvenWhenItsStateIsNotLooked() {
        SubjectStates states = new SubjectStates(services(), OBSERVATION);

        current = List.of(llama("1", true));
        states.tick(COVERAGE, changed -> false);
        for (int tick = 0; tick < 5; tick++) {
            current = List.of(llama("1", false));
            states.tick(COVERAGE, changed -> false);
        }

        assertEquals(List.of("+minecraft:llama", "minecraft:llama:1"), events);
        assertEquals(java.util.Set.of(LLAMA.subject()), states.present());
    }

    private static SubjectSample player(String state) {
        return sample(PLAYER, true, state);
    }

    private static SubjectSample llama(String state, boolean changed) {
        return sample(LLAMA, changed, state);
    }

    private static SubjectSample sample(CaptureSubject subject, boolean changed, String state) {
        return new SubjectSample(subject, changed, () -> {
            if (subject == LLAMA) {
                signatureCalls.incrementAndGet();
            }
            return state.hashCode();
        }, () -> new Reading(subject.label(), state));
    }

    /** A reading that names its changes after the states it connects. */
    private record Reading(String label, String state) implements SubjectSample.Reading {
        @Override
        public List<Object> packets() {
            return List.of(label + ":" + state);
        }

        @Override
        public List<Object> changesSince(SubjectSample.Reading previous) {
            return List.of(label + ":" + ((Reading) previous).state() + "->" + state);
        }
    }

    private ArgusServices services() {
        ArgusPublisher publisher = new ArgusPublisher() {
            @Override
            public void publish(UUID observationId, UUID sceneId, String world, Object packet) {
            }

            @Override
            public void publishGlobal(UUID observationId, Object packet) {
            }

            @Override
            public void publishState(UUID observationId, CaptureSubject subject, Object packet) {
                assertEquals(OBSERVATION, observationId);
                published.add((String) packet);
                events.add((String) packet);
            }

            @Override
            public void publishPresence(UUID observationId, CaptureSubject subject, boolean present) {
                assertEquals(OBSERVATION, observationId);
                events.add((present ? "+" : "-") + subject.label());
            }

            @Override
            public void publishBlockState(UUID observationId, String world, Object packet) {
            }

            @Override
            public void sceneClosed(UUID sceneId) {
            }
        };
        ArgusPlatform platform = new ArgusPlatform() {
            @Override
            public ArgusEye openEye(EyeSpec spec, Consumer<Object> packets) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<Object> unbundle(Object packet) {
                return List.of(packet);
            }

            @Override
            public Optional<ClientboundPacketDefinition<?>> definition(Object packet) {
                return Optional.empty();
            }

            @Override
            public Object forgetChunk(int chunkX, int chunkZ) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Object removeEntities(int[] entityIds) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int trackingRangeBlocks(String world) {
                return 48;
            }

            @Override
            public List<WatchValue<?>> serverValues(
                java.util.function.Supplier<dev.voldechse.replayframework.api.recording.RecordingScope> coverage,
                dev.voldechse.replayframework.api.recording.ScoreboardSource scoreboard) {
                return List.of();
            }

            @Override
            public List<WatchValue<?>> worldValues(
                    String world, java.util.function.Supplier<dev.voldechse.replayframework.api.recording.RecordingScope> coverage) {
                return List.of();
            }

            @Override
            public List<PlayerAnchor> players() {
                return List.of();
            }

            @Override
            public List<SubjectSample> subjects(
                    String world, Collection<CuboidRegion> areas, java.util.function.Predicate<Object> changed) {
                assertEquals("minecraft:overworld", world);
                return current;
            }

            @Override
            public Optional<List<BlockSample>> blockStates(String world, int chunkX, int chunkZ) {
                return Optional.of(List.of());
            }

            @Override
            public Optional<BlockSample> blockState(String world, BlockPosition position) {
                return Optional.empty();
            }

            @Override
            public boolean chunkLoaded(String world, int chunkX, int chunkZ) {
                return true;
            }

            @Override
            public Object blockStateRemoved(BlockPosition position) {
                return position;
            }
        };
        return new ArgusServices(platform, publisher, () -> 0L, failure -> {
            throw new AssertionError(failure);
        }, () -> false);
    }
}
