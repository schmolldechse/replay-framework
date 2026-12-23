package dev.voldechse.replayframework.adapter.paper.argus;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.capture.CaptureSubject;
import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.argus.eye.ArgusEye;
import dev.voldechse.replayframework.adapter.paper.argus.eye.EyeSpec;
import dev.voldechse.replayframework.adapter.paper.argus.eye.PlayerAnchor;
import dev.voldechse.replayframework.adapter.paper.argus.platform.ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.argus.platform.BlockSample;
import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.argus.sink.ArgusSinks;
import dev.voldechse.replayframework.adapter.paper.argus.sink.BlockStateSink;
import dev.voldechse.replayframework.adapter.paper.argus.sink.GlobalSceneSink;
import dev.voldechse.replayframework.adapter.paper.argus.sink.SubjectStateSink;
import dev.voldechse.replayframework.adapter.paper.argus.sink.WorldSceneSink;
import dev.voldechse.replayframework.adapter.paper.argus.value.PlayerListValue;
import dev.voldechse.replayframework.adapter.paper.argus.value.WatchValue;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneMembership;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.ObserverOptions;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class ArgusTest {

    private static final Key WORLD = Key.key("minecraft:overworld");
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000a1e7");
    private static final UUID SAM = UUID.fromString("00000000-0000-0000-0000-000000005a40");
    private static final RecordingScope WORLD_SCOPE = RecordingScope.builder().addWorld(WORLD).build();
    private static final UUID OBSERVATION = UUID.randomUUID();
    /** Wider than one eye reaches at a tracking range of 64 blocks: two eyes. */
    private static final CuboidRegion TWO_EYES = region(0, 0, 119, 15);

    private final FakePlatform platform = new FakePlatform();
    private final List<Object> published = new ArrayList<>();
    private final List<UUID> observations = new ArrayList<>();
    private final List<UUID> closedScenes = new ArrayList<>();
    private final List<Throwable> failures = new ArrayList<>();
    private final AtomicLong tick = new AtomicLong();
    private final Argus argus = new Argus(
            platform,
            new ArgusSinks(
                    new GlobalSceneSink() {
                        @Override
                        public void publish(UUID observationId, Object packet) {
                            published.add(packet);
                        }
                    },
                    new WorldSceneSink() {
                        @Override
                        public void publish(UUID observationId, UUID sceneId, String world, Object packet) {
                            published.add(packet);
                            observations.add(observationId);
                        }

                        @Override
                        public void sceneClosed(UUID sceneId) {
                            closedScenes.add(sceneId);
                        }
                    },
                    new SubjectStateSink() {
                        @Override
                        public void presence(
                                UUID observationId,
                                CaptureSubject subject,
                                boolean present) {
                        }

                        @Override
                        public void state(
                                UUID observationId,
                                CaptureSubject subject,
                                Object packet) {
                        }
                    },
                    new BlockStateSink() {
                        @Override
                        public void publish(UUID observationId, String world, Object packet) {
                        }
                    }),
            tick::get,
            failures::add);

    @Test
    void aWatchCoversWhatItsEyesSee() {
        argus.watch(request(scope(region(0, 0, 15, 15)), OBSERVATION));

        assertEquals(List.of(OBSERVATION),
                argus.covering(new TrackTarget.World(WORLD.asString()), new BlockPosition(8, 64, 8)));
        assertEquals(List.of(OBSERVATION), argus.covering(new TrackTarget.World(WORLD.asString()), null));
        assertEquals(List.of(),
                argus.covering(new TrackTarget.World(WORLD.asString()), new BlockPosition(100_000, 64, 8)));
        assertEquals(List.of(), argus.covering(new TrackTarget.World("minecraft:the_nether"), null));
    }

    @Test
    void overlappingWatchesEachCoverAPlaceUntilTheyClose() {
        UUID other = UUID.randomUUID();
        SceneObservation.Watch first = argus.watch(request(scope(region(0, 0, 15, 15)), OBSERVATION));
        argus.watch(request(scope(region(0, 0, 31, 31)), other));
        TrackTarget overworld = new TrackTarget.World(OVERWORLD);

        assertEquals(List.of(OBSERVATION, other), argus.covering(overworld, new BlockPosition(8, 64, 8)));

        first.close();

        assertEquals(List.of(other), argus.covering(overworld, new BlockPosition(8, 64, 8)));
    }

    /** Which player's connection completed a chat message must not decide who records it. */
    @Test
    void whatAppliesInEveryWorldBelongsToEveryRecordingThatSeesAnything() {
        UUID nobodyThere = UUID.randomUUID();
        argus.watch(request(scope(region(0, 0, 15, 15)), OBSERVATION));
        argus.watch(request(WORLD_SCOPE, nobodyThere));

        assertEquals(List.of(OBSERVATION), argus.covering(new TrackTarget.Global(), null));
    }

    @Test
    void coversWhatItsEyesSeeBeyondTheRegion() {
        // One eye at (8, 8) with view distance 2 receives three chunks each way.
        Coverage coverage = argus.watch(request(scope(region(0, 0, 15, 15)), OBSERVATION)).coverage();

        assertEquals(new Coverage(List.of(new Coverage.Area(OVERWORLD, -40, -40, 56, 56))), coverage);
    }

    @Test
    void opensEyesOnTheNextTickAndDrivesThem() {
        argus.watch(request(scope(region(0, 0, 15, 15)), OBSERVATION));
        assertTrue(platform.eyes.isEmpty());

        argus.tick();
        argus.tick();

        assertEquals(1, platform.eyes.size());
        assertEquals(2, platform.eyes.get(0).ticks);
    }

    @Test
    void neverOpensAWatchThatWasClosedFirst() {
        argus.watch(request(scope(region(0, 0, 15, 15)), OBSERVATION)).close();

        argus.tick();

        assertTrue(platform.eyes.isEmpty());
    }

    @Test
    void rejectsAScopeBeyondTheEyeBudget() {
        assertThrows(IllegalArgumentException.class,
                () -> argus.watch(new SceneObservation.Request(
                        OBSERVATION, scope(region(0, 0, 4999, 4999)), Set.of(),
                        ObserverOptions.builder().maxEyesPerRegion(8).build())));
        // Without a budget the same region is accepted.
        argus.watch(request(scope(region(0, 0, 4999, 4999)), OBSERVATION));
    }

    @Test
    void publishesSharedStateOnceAcrossTheEyesOfAWatch() {
        argus.watch(request(scope(TWO_EYES), OBSERVATION));
        argus.tick();
        FakeEye first = platform.eyes.get(0);
        FakeEye second = platform.eyes.get(1);
        Move move = new Move();

        first.receive(new Chunk(1, 1, true));
        second.receive(new Chunk(1, 1, true));
        first.receive(move);
        second.receive(move);
        first.receive(new Chunk(1, 1, false));
        second.receive(new Chunk(1, 1, false));

        assertEquals(
                List.of(new Chunk(1, 1, true), move, new Chunk(1, 1, false)),
                published);
        assertEquals(List.of(OBSERVATION, OBSERVATION, OBSERVATION), observations);
        assertTrue(failures.isEmpty());
    }

    @Test
    void dropsViewLocalPacketsAndPacketsWithoutDefinition() {
        FakeEye eye = openSingleEye();

        eye.receive(new Local());
        eye.receive("not a captured packet");

        assertTrue(published.isEmpty());
    }

    @Test
    void leavesPlayerOnlyPacketsToTheEars() {
        FakeEye eye = openSingleEye();

        eye.receive(new Chat());

        assertTrue(published.isEmpty());
    }

    @Test
    void dropsTheWholePairingBundleOfAnEntityAnotherEyeHolds() {
        argus.watch(request(scope(TWO_EYES), OBSERVATION));
        argus.tick();
        Spawn spawn = new Spawn(7);
        Move firstData = new Move();
        Move secondData = new Move();

        platform.eyes.get(0).receive(new Bundle(List.of(spawn, firstData)));
        platform.eyes.get(1).receive(new Bundle(List.of(new Spawn(7), secondData)));

        assertEquals(List.of(spawn, firstData), published);
    }

    @Test
    void narrowsAnEntityRemovalToWhatLeftTheScene() {
        argus.watch(request(scope(TWO_EYES), OBSERVATION));
        argus.tick();
        FakeEye first = platform.eyes.get(0);
        FakeEye second = platform.eyes.get(1);
        first.receive(new Spawn(1));
        first.receive(new Spawn(2));
        second.receive(new Spawn(2));
        published.clear();

        first.receive(new Remove(new int[] {1, 2}));

        Remove narrowed = assertInstanceOf(Remove.class, published.get(0));
        assertArrayEquals(new int[] {1}, narrowed.ids());
        assertEquals(1, published.size());
    }

    @Test
    void keepsTheScenesOfTwoWatchesApart() {
        UUID other = UUID.randomUUID();
        argus.watch(request(scope(region(0, 0, 15, 15)), OBSERVATION));
        argus.watch(request(scope(region(8, 8, 23, 23)), other));
        argus.tick();
        Move move = new Move();

        platform.eyes.get(0).receive(new Chunk(1, 1, true));
        platform.eyes.get(1).receive(new Chunk(1, 1, true));
        platform.eyes.get(0).receive(move);
        platform.eyes.get(1).receive(move);

        assertEquals(
                List.of(new Chunk(1, 1, true), new Chunk(1, 1, true), move, move),
                published);
        assertEquals(List.of(OBSERVATION, other, OBSERVATION, other), observations);
    }

    @Test
    void unloadsEverythingAClosedWatchWasHolding() {
        SceneObservation.Watch closing = argus.watch(request(scope(region(0, 0, 15, 15)), OBSERVATION));
        argus.watch(request(scope(region(8, 8, 23, 23)), UUID.randomUUID()));
        argus.tick();
        FakeEye first = platform.eyes.get(0);
        FakeEye second = platform.eyes.get(1);
        first.receive(new Chunk(0, 0, true));
        first.receive(new Spawn(5));
        second.receive(new Chunk(0, 0, true));
        published.clear();
        observations.clear();

        closing.close();
        argus.tick();

        assertTrue(first.closed);
        assertFalse(second.closed);
        assertEquals(2, published.size());
        assertEquals(new Chunk(0, 0, false), published.get(0));
        assertArrayEquals(new int[] {5}, ((Remove) published.get(1)).ids());
        assertEquals(List.of(OBSERVATION, OBSERVATION), observations);
        assertEquals(1, closedScenes.size());
    }

    @Test
    void publishesSampledWorldStateIntoTheSceneOfItsWatch() {
        openSingleEye();
        platform.ambientChanges.add("rain");

        argus.tick();

        assertEquals(List.of("rain"), published);
        assertEquals(List.of(OBSERVATION), observations);
    }

    @Test
    void reportsAFailingPacketInsteadOfThrowingIntoTheServer() {
        FakeEye eye = openSingleEye();

        eye.receive(new Broken());

        assertEquals(1, failures.size());
        assertTrue(published.isEmpty());
    }

    @Test
    void closesEveryEyeOnShutdownWithoutPublishing() {
        FakeEye eye = openSingleEye();
        eye.receive(new Chunk(0, 0, true));
        published.clear();

        argus.close();
        eye.receive(new Move());

        assertTrue(eye.closed);
        assertTrue(published.isEmpty());
    }

    @Test
    void followsAPlayerAndMovesWithIt() {
        platform.online(alex(OVERWORLD, 10.0, 64.0, 20.0, true));
        argus.watch(request(WORLD_SCOPE, OBSERVATION));
        step();

        FakeEye eye = platform.eyes.get(0);
        assertEquals(new EyeSpec(OVERWORLD, 10.0, 64.0, 20.0, 10), eye.spec);

        platform.online(alex(OVERWORLD, 40.0, 70.0, -5.0, true));
        step();

        assertEquals(List.of(40.0, 70.0, -5.0), eye.position);
        assertEquals(1, platform.eyes.size());
    }

    @Test
    void keepsTheEyeWhereThePlayerDiedUntilTheRespawn() {
        platform.online(alex(OVERWORLD, 10.0, 64.0, 20.0, true));
        argus.watch(request(WORLD_SCOPE, OBSERVATION));
        step();
        FakeEye eye = platform.eyes.get(0);

        platform.online(alex(OVERWORLD, 10.0, 60.0, 20.0, false));
        step();
        assertEquals(List.of(), eye.position);

        platform.online(alex(OVERWORLD, 0.0, 64.0, 0.0, true));
        step();
        assertEquals(List.of(0.0, 64.0, 0.0), eye.position);
        assertFalse(eye.closed);
    }

    @Test
    void reopensTheEyeInTheWorldThePlayerChangedTo() {
        platform.online(alex(OVERWORLD, 10.0, 64.0, 20.0, true));
        argus.watch(request(RecordingScope.builder().build(), OBSERVATION));
        step();
        FakeEye first = platform.eyes.get(0);
        first.receive(new Chunk(0, 1, true));
        published.clear();

        platform.online(alex(NETHER, 1.0, 64.0, 2.0, true));
        step();

        assertTrue(first.closed);
        assertEquals(NETHER, platform.eyes.get(1).spec.world());
        assertEquals(List.of(new Chunk(0, 1, false)), published);
    }

    @Test
    void keepsObservingForTheGracePeriodAfterThePlayerLeft() {
        platform.online(alex(OVERWORLD, 10.0, 64.0, 20.0, true));
        argus.watch(request(WORLD_SCOPE, OBSERVATION, Duration.ofSeconds(1)));
        step();
        FakeEye eye = platform.eyes.get(0);

        platform.online();
        for (int i = 0; i < 20; i++) {
            step();
            assertFalse(eye.closed, "closed after " + (i + 1) + " ticks");
        }
        step();

        assertTrue(eye.closed);
    }

    @Test
    void followsAgainWhenThePlayerReturnsWithinTheGracePeriod() {
        platform.online(alex(OVERWORLD, 10.0, 64.0, 20.0, true));
        argus.watch(request(WORLD_SCOPE, OBSERVATION, Duration.ofSeconds(1)));
        step();
        FakeEye eye = platform.eyes.get(0);

        platform.online();
        for (int i = 0; i < 10; i++) {
            step();
        }
        platform.online(alex(OVERWORLD, 12.0, 64.0, 20.0, true));
        for (int i = 0; i < 30; i++) {
            step();
        }

        assertFalse(eye.closed);
        assertEquals(1, platform.eyes.size());
        assertEquals(List.of(12.0, 64.0, 20.0), eye.position);
    }

    @Test
    void closesAtOnceWithoutAGracePeriod() {
        platform.online(alex(OVERWORLD, 10.0, 64.0, 20.0, true));
        argus.watch(request(WORLD_SCOPE, OBSERVATION, Duration.ZERO));
        step();

        platform.online();
        step();

        assertTrue(platform.eyes.get(0).closed);
    }

    @Test
    void followsOnlyTheParticipantsOfARecording() {
        platform.online(alex(OVERWORLD, 0.0, 64.0, 0.0, true), sam(OVERWORLD, 100.0, 64.0, 0.0));
        argus.watch(new SceneObservation.Request(
                OBSERVATION, WORLD_SCOPE, Set.of(SAM), ObserverOptions.defaults()));
        step();

        assertEquals(1, platform.eyes.size());
        assertEquals(100.0, platform.eyes.get(0).spec.x());
    }

    @Test
    void followsEveryPlayerUnlessABudgetIsSet() {
        platform.online(alex(OVERWORLD, 0.0, 64.0, 0.0, true), sam(OVERWORLD, 100.0, 64.0, 0.0));
        argus.watch(request(WORLD_SCOPE, OBSERVATION));
        argus.watch(new SceneObservation.Request(
                UUID.randomUUID(), WORLD_SCOPE, Set.of(),
                ObserverOptions.builder().maxCompanions(1).build()));
        step();

        assertEquals(3, platform.eyes.size());
    }

    @Test
    void followsNobodyForAScopeOfRegionsOnly() {
        platform.online(alex(OVERWORLD, 0.0, 64.0, 0.0, true));
        argus.watch(request(scope(region(0, 0, 15, 15)), OBSERVATION));
        step();

        assertEquals(1, platform.eyes.size());
        assertEquals(8.0, platform.eyes.get(0).spec.x());
    }

    @Test
    void publishesThePlayerListAsItChangesWhoeverIsLeftToReceiveIt() {
        platform.online(alex(OVERWORLD, 0.0, 64.0, 0.0, true), sam(OVERWORLD, 100.0, 64.0, 0.0));
        argus.watch(request(WORLD_SCOPE, OBSERVATION));
        step();
        published.clear();

        platform.online();
        step();

        assertEquals(
                List.of(new PlayerInfoRemove(List.of(ALEX, SAM).stream().sorted().toList())),
                published.stream().filter(PlayerInfoRemove.class::isInstance).toList());
    }

    @Test
    void coversWhereItsCompanionsAre() {
        platform.online(alex(OVERWORLD, 0.0, 64.0, 0.0, true));
        // Argus learns who is online on its tick; the initial coverage uses that.
        step();
        assertEquals(new Coverage(List.of(new Coverage.Area(OVERWORLD, -176, -176, 176, 176))),
                argus.watch(request(WORLD_SCOPE, OBSERVATION)).coverage());
        SceneObservation.Watch watch = argus.watch(request(WORLD_SCOPE, OBSERVATION));
        step();

        platform.online(alex(OVERWORLD, 1000.0, 64.0, 0.0, true));
        step();

        assertEquals(new Coverage(List.of(new Coverage.Area(OVERWORLD, 824, -176, 1176, 176))), watch.coverage());
    }

    @Test
    void coversNothingWhileNobodyIsThereWhateverTheScopeNames() {
        for (RecordingScope scope : List.of(WORLD_SCOPE, RecordingScope.builder().build())) {
            SceneObservation.Watch watch = argus.watch(request(scope, UUID.randomUUID()));
            step();

            assertEquals(Coverage.NOTHING, watch.coverage());
            assertEquals(List.of(), argus.covering(new TrackTarget.World(OVERWORLD), new BlockPosition(8, 64, 8)));
            assertEquals(List.of(), argus.covering(new TrackTarget.World(OVERWORLD), null));
            watch.close();
            step();
        }
    }

    /** A recording that follows Alex must not go on with what is around other players. */
    @Test
    void stopsRecordingWhenTheLastFollowedPlayerHasLeft() {
        platform.online(alex(OVERWORLD, 0.0, 64.0, 0.0, true), sam(OVERWORLD, 5000.0, 64.0, 5000.0));
        platform.subjects = List.of(new CaptureSubject(
                TrackSubject.entity(new UUID(0L, 9L)), "", Optional.of("minecraft:donkey")));
        SceneObservation.Watch watch = argus.watch(new SceneObservation.Request(
                OBSERVATION, WORLD_SCOPE, Set.of(ALEX),
                ObserverOptions.builder().gracePeriod(Duration.ofMillis(100)).build()));
        step();
        assertEquals(1, watch.subjects().size());
        BlockPosition besideSam = new BlockPosition(5000, 64, 5000);

        platform.online(sam(OVERWORLD, 5000.0, 64.0, 5000.0));
        for (int ticks = 0; ticks < 5; ticks++) {
            step();
        }

        assertEquals(Coverage.NOTHING, watch.coverage());
        assertEquals(List.of(), argus.covering(new TrackTarget.World(OVERWORLD), besideSam));
        assertEquals(Set.of(), watch.subjects(), "what was around Alex is no longer part of the recording");
    }

    private void step() {
        tick.incrementAndGet();
        argus.tick();
    }

    private static PlayerAnchor alex(String world, double x, double y, double z, boolean alive) {
        return new PlayerAnchor(ALEX, world, x, y, z, alive, 10);
    }

    private static PlayerAnchor sam(String world, double x, double y, double z) {
        return new PlayerAnchor(SAM, world, x, y, z, true, 10);
    }

    private static SceneObservation.Request request(RecordingScope scope, UUID observation) {
        return new SceneObservation.Request(observation, scope, Set.of(), ObserverOptions.defaults());
    }

    private static SceneObservation.Request request(
            RecordingScope scope, UUID observation, Duration grace) {
        return new SceneObservation.Request(
                observation, scope, Set.of(), ObserverOptions.builder().gracePeriod(grace).build());
    }

    @Test
    void anEntityThatAppearsBringsItsEffectsAlong() {
        platform.effects.put(7, List.of("speed", "haste"));
        FakeEye eye = openSingleEye();
        published.clear();

        Move first = new Move();
        eye.receive(new Bundle(List.of(new Spawn(7), first)));

        assertEquals(List.of(new Spawn(7), "speed", "haste", first), published);
    }

    @Test
    void anEntityAnotherEyeHoldsAlreadyDoesNotRepeatItsEffects() {
        platform.effects.put(7, List.of("speed"));
        argus.watch(request(scope(region(0, 0, 400, 15)), OBSERVATION));
        argus.tick();
        assertTrue(platform.eyes.size() > 1);
        platform.eyes.get(0).receive(new Spawn(7));
        published.clear();

        platform.eyes.get(1).receive(new Bundle(List.of(new Spawn(7), new Move())));

        assertEquals(List.of(), published);
    }

    @Test
    void aChangeOfAnEntityBelongsToTheScenesThatShowItNow() {
        FakeEye eye = openSingleEye();
        eye.receive(new Spawn(7));
        published.clear();

        argus.entityChanged(WORLD.asString(), 7, List.of("speed"));
        argus.entityChanged(WORLD.asString(), 8, List.of("of an entity nobody sees"));
        argus.entityChanged("minecraft:the_nether", 7, List.of("of another world"));
        assertEquals(List.of("speed"), published);

        eye.receive(new Remove(new int[] {7}));
        published.clear();
        argus.entityChanged(WORLD.asString(), 7, List.of("too late"));
        assertEquals(List.of(), published);
    }

    private FakeEye openSingleEye() {
        argus.watch(request(scope(region(0, 0, 15, 15)), OBSERVATION));
        argus.tick();
        return platform.eyes.get(0);
    }

    private static RecordingScope scope(CuboidRegion region) {
        return RecordingScope.builder().addRegion(region).build();
    }

    private static CuboidRegion region(int minX, int minZ, int maxX, int maxZ) {
        return new CuboidRegion(
                WORLD, new BlockPosition(minX, 0, minZ), new BlockPosition(maxX, 0, maxZ));
    }

    private record Chunk(int x, int z, boolean gained) {}

    private record Spawn(int id) {}

    private record Remove(int[] ids) {}

    private record Bundle(List<Object> parts) {}

    private record PlayerInfoRemove(List<UUID> players) {}

    private static final class Move {}

    private static final class Local {}

    /** What the server sends to the players it lists, and also to an eye when a loop reaches it. */
    private static final class Chat {}

    private static final class Broken {}

    private static final class FakeEye implements ArgusEye {
        private final Consumer<Object> packets;
        private EyeSpec spec;
        private List<Double> position = List.of();
        private int ticks;
        private boolean closed;

        private FakeEye(Consumer<Object> packets) {
            this.packets = packets;
        }

        private void receive(Object packet) {
            packets.accept(packet);
        }

        @Override
        public void tick() {
            ticks++;
        }

        @Override
        public void moveTo(double x, double y, double z) {
            position = List.of(x, y, z);
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static final class FakePlatform implements ArgusPlatform {
        private final List<FakeEye> eyes = new ArrayList<>();
        private final List<Object> ambientChanges = new ArrayList<>();
        private final Map<Integer, List<Object>> effects = new HashMap<>();
        private List<PlayerAnchor> players = List.of();
        private List<CaptureSubject> subjects = List.of();

        private void online(PlayerAnchor... online) {
            players = List.of(online);
        }

        @Override
        public List<PlayerAnchor> players() {
            return players;
        }

        @Override
        public List<SubjectSample> subjects(
                String world,
                java.util.Collection<Coverage.Area> areas,
                java.util.function.Predicate<Object> changed) {
            return subjects.stream().map(subject -> new SubjectSample(subject, false, () -> 1L, () -> List::of)).toList();
        }

        @Override
        public java.util.Optional<BlockSample> blockState(
                String world, BlockPosition position) {
            return java.util.Optional.empty();
        }

        @Override
        public boolean chunkLoaded(String world, int chunkX, int chunkZ) {
            return true;
        }

        @Override
        public java.util.Optional<List<BlockSample>> blockStates(String world, int chunkX, int chunkZ) {
            return java.util.Optional.of(List.of());
        }

        @Override
        public Object blockStateRemoved(BlockPosition position) {
            return position;
        }

        @Override
        public ArgusEye openEye(EyeSpec spec, Consumer<Object> packets) {
            FakeEye eye = new FakeEye(packets);
            eye.spec = spec;
            eyes.add(eye);
            return eye;
        }

        @Override
        public List<Object> unbundle(Object packet) {
            return packet instanceof Bundle bundle ? bundle.parts() : List.of(packet);
        }

        @Override
        public Optional<ClientboundPacketDefinition<?>> definition(Object packet) {
            return switch (packet) {
                case Chunk chunk -> Optional.of(new Definition(
                        PacketDistribution.VIEW_MEMBERSHIP,
                        chunk.gained()
                                ? SceneMembership.chunkGained(chunk.x(), chunk.z())
                                : SceneMembership.chunkLost(chunk.x(), chunk.z())));
                case Spawn spawn -> Optional.of(new Definition(
                        PacketDistribution.VIEW_MEMBERSHIP, SceneMembership.entityGained(spawn.id())));
                case Remove remove -> Optional.of(new Definition(
                        PacketDistribution.VIEW_MEMBERSHIP, SceneMembership.entitiesLost(remove.ids())));
                case Move ignored -> Optional.of(new Definition(PacketDistribution.BROADCAST, null));
                case Local ignored -> Optional.of(new Definition(PacketDistribution.VIEW_LOCAL, null));
                case Chat ignored -> Optional.of(new Definition(PacketDistribution.PLAYER_ONLY, null));
                case Broken ignored -> Optional.of(new Definition(
                        PacketDistribution.VIEW_MEMBERSHIP, null));
                default -> Optional.empty();
            };
        }

        @Override
        public Object forgetChunk(int chunkX, int chunkZ) {
            return new Chunk(chunkX, chunkZ, false);
        }

        @Override
        public List<Object> effects(String world, int entityId) {
            return effects.getOrDefault(entityId, List.of());
        }

        @Override
        public Object removeEntities(int[] entityIds) {
            return new Remove(entityIds);
        }

        @Override
        public int trackingRangeBlocks(String world) {
            return 64;
        }

        @Override
        public List<WatchValue<?>> serverValues(
                java.util.function.Supplier<Coverage> coverage,
                ScoreboardSource scoreboard) {
            return List.of(new PlayerListValue<PlayerAnchor>() {
                @Override
                protected List<PlayerAnchor> players() {
                    return FakePlatform.this.players();
                }

                @Override
                protected UUID id(PlayerAnchor player) {
                    return player.id();
                }

                @Override
                protected List<Object> shown(PlayerAnchor player) {
                    return List.of(player.id());
                }

                @Override
                protected Object add(List<PlayerAnchor> players) {
                    return "players " + players.size();
                }

                @Override
                protected Object remove(List<UUID> players) {
                    return new PlayerInfoRemove(players);
                }
            });
        }

        @Override
        public List<WatchValue<?>> worldValues(
                String world, java.util.function.Supplier<Coverage> coverage) {
            return List.of(new WatchValue<List<Object>>() {
                @Override
                public String key() {
                    return "queued";
                }

                @Override
                public List<Object> read() {
                    List<Object> queued = List.copyOf(ambientChanges);
                    ambientChanges.clear();
                    return queued;
                }

                @Override
                public List<Object> packets(List<Object> queued) {
                    return queued;
                }

                @Override
                public boolean changed(List<Object> sent, List<Object> current) {
                    return !current.isEmpty();
                }
            });
        }
    }

    private static final class Definition extends ClientboundPacketDefinition<Object> {
        private final PacketDistribution distribution;
        private final SceneMembership membership;

        private Definition(PacketDistribution distribution, SceneMembership membership) {
            super("minecraft:test", PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE));
            this.distribution = distribution;
            this.membership = membership;
        }

        @Override
        public PacketDistribution distribution() {
            return distribution;
        }

        @Override
        public SceneMembership sceneMembership(Object decodedPacket) {
            if (membership == null) {
                throw new IllegalStateException("no membership");
            }
            return membership;
        }
    }
}
