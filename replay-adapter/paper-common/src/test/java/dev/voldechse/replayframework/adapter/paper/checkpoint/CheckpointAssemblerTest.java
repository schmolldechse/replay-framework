package dev.voldechse.replayframework.adapter.paper.checkpoint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.capture.CapturePoint;
import dev.voldechse.replayframework.adapter.capture.CaptureSubject;
import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointResult;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointTask;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot.ChunkPackets;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot.Contribution;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot.ScenePackets;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot.StatePackets;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.api.recording.ChunkLoadingPolicy;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

class CheckpointAssemblerTest {

    private static final String WORLD = "minecraft:world";

    private static final TestDefinition CHUNK = new TestDefinition(
            10, "minecraft:test_chunk", PacketCheckpointFamily.CHUNK_LIGHT, false, true);
    private static final TestDefinition PLAYER_INFO = new TestDefinition(
            40, "minecraft:test_player_info", PacketCheckpointFamily.GLOBAL_STATE, true, true);
    private static final TestDefinition SPAWN = new TestDefinition(
            20, "minecraft:test_spawn", PacketCheckpointFamily.ENTITY_SPAWN, false, true);
    private static final TestDefinition SOUND = new TestDefinition(
            30, "minecraft:test_sound", null, false, false);

    @Test
    void ordersAndChecksTheScene() {
        CheckpointSnapshot snapshot = snapshot(List.of(
                blueprint(SPAWN, "entity:10"),
                blueprint(SOUND, "sound:1"),
                blueprint(SPAWN, "entity:9"),
                blueprint(CHUNK, "chunk:0,0")));

        BarrierCheckpointResult capture = assembler(snapshot, CheckpointAssemblerTest::encode)
                .capture(request()).toCompletableFuture().join();

        List<RawPacketFrame> frames = frames(capture, new TrackTarget.World(WORLD));
        assertEquals(List.of("chunk:0,0", "entity:9", "entity:10"),
                frames.stream().map(frame -> new String(frame.payload().toByteArray(), StandardCharsets.UTF_8)).toList());
        assertEquals(List.of(10, 20, 20), frames.stream().map(RawPacketFrame::packetId).toList());
        assertEquals(POINT, capture.opening());
        assertEquals(POINT, capture.closing());
    }

    @Test
    void refusesAScenePacketThatBelongsToAnotherTrack() {
        CheckpointAssembler assembler = assembler(
                snapshot(List.of(blueprint(PLAYER_INFO, "player:1"))), CheckpointAssemblerTest::encode);

        Throwable failure = assertThrows(
                Exception.class, assembler.capture(request()).toCompletableFuture()::join);

        // The tab list applies in every world, so no world's track may hold it.
        assertInstanceOf(IncompatibleAdapterException.class, failure.getCause());
    }

    @Test
    void encodesStatesInTheOrderInWhichTheyWereReadAndKeepsTheTracksInOrder() {
        TrackTarget subject = new TrackTarget.Subject(new CaptureSubject(
                TrackSubject.entity(UUID.randomUUID()), "", Optional.of("minecraft:llama")));
        TrackTarget containers = new TrackTarget.Container("minecraft:a");
        CheckpointSnapshot snapshot = new CheckpointSnapshot(POINT, POINT, List.of(
                new Contribution(subject, new StatePackets(List.of("b", "a"))),
                new Contribution(containers, new StatePackets(List.of("c")))));
        CheckpointCodec codec = new CheckpointCodec() {
            @Override
            public EncodedPacket encode(PacketBlueprint blueprint) {
                throw new AssertionError("no scene packets");
            }

            @Override
            public StatePacket encodeStatePacket(Object nativePacket) {
                return new StatePacket(7, PacketPayload.copyOf(nativePacket.toString().getBytes(StandardCharsets.UTF_8)));
            }
        };

        BarrierCheckpointResult capture = assembler(snapshot, codec).capture(request()).toCompletableFuture().join();

        assertEquals(List.of(subject, containers),
                capture.contributions().stream().map(BarrierCheckpointResult.Contribution::target).toList());
        assertEquals(List.of("b", "a"), frames(capture, subject).stream()
                .map(frame -> new String(frame.payload().toByteArray(), StandardCharsets.UTF_8)).toList());
        assertEquals(1, frames(capture, containers).size());
    }

    @Test
    void refusesACodecThatChangesTheTarget() {
        CheckpointSnapshot snapshot = snapshot(List.of(blueprint(SPAWN, "entity:9")));
        CheckpointAssembler assembler = assembler(snapshot, blueprint -> new EncodedPacket(
                blueprint.descriptorTypeName(), PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND,
                SPAWN.packetId, blueprint.family(), blueprint.worldKey(), "entity:10", PacketPayload.copyOf(new byte[0])));

        CompletableFuture<BarrierCheckpointResult> capture =
                assembler.capture(request()).toCompletableFuture();

        Throwable failure = assertThrows(Exception.class, capture::join);
        assertTrue(failure.getCause() instanceof IncompatibleAdapterException, failure.toString());
    }

    @Test
    void refusesACheckpointPacketWithoutFamily() {
        TestDefinition orphan = new TestDefinition(50, "minecraft:test_orphan", null, false, true);
        PacketRegistry registry = PacketRegistry.of(List.of(orphan.descriptor()));

        assertThrows(IncompatibleAdapterException.class, () -> new CheckpointAssembler(
                registry,
                new ClientboundPacketDefinitionCatalog<>(List.of(orphan)),
                source(snapshot(List.of()), coverage(orphan)),
                CheckpointAssemblerTest::encode,
                Runnable::run));
    }

    @Test
    void refusesASnapshotDescriptorWithoutDeclaredGenerator() {
        TestDefinition missing = new TestDefinition(
                60, "minecraft:test_missing_generator", PacketCheckpointFamily.ENTITY_SPAWN, false, true);
        PacketRegistry registry = PacketRegistry.of(List.of(missing.descriptor()));

        assertThrows(IncompatibleAdapterException.class, () -> new CheckpointAssembler(
                registry,
                new ClientboundPacketDefinitionCatalog<>(List.of(missing)),
                source(snapshot(List.of()), CheckpointCoverage.of()),
                CheckpointAssemblerTest::encode,
                Runnable::run));
    }

    /** Equal chunks must have equal parts at every barrier, so their packets are ordered, whatever order they were read in. */
    @Test
    void everyChunkIsAPartOfTheTerrain() {
        TestDefinition terrain = new TestDefinition(
                10, "minecraft:test_chunk", PacketCheckpointFamily.CHUNK_LIGHT, false, true) {
            @Override
            public SceneTrack sceneTrack() {
                return SceneTrack.TERRAIN;
            }
        };
        TrackTarget target = new TrackTarget.Terrain(WORLD);
        List<ChunkPackets.Chunk> chunks = List.of(
                new ChunkPackets.Chunk(new ChunkRef(WORLD, -1, 2), List.of(
                        blueprint(terrain, "block:7,0,0"), blueprint(terrain, "block:3,0,0"))),
                new ChunkPackets.Chunk(new ChunkRef(WORLD, 0, -2), List.of(blueprint(terrain, "chunk:0,-2"))));
        CheckpointAssembler assembler = new CheckpointAssembler(
                PacketRegistry.of(List.of(terrain.descriptor())),
                new ClientboundPacketDefinitionCatalog<>(List.of(terrain)),
                source(new CheckpointSnapshot(POINT, POINT, List.of(new Contribution(target, new ChunkPackets(chunks)))),
                        coverage(terrain)),
                blueprint -> encode(blueprint, terrain),
                Runnable::run);

        List<StatePart> parts = assembler.capture(request()).toCompletableFuture().join()
                .contributions().getFirst().state();

        assertEquals(List.of(new ChunkRef(WORLD, -1, 2).key(), new ChunkRef(WORLD, 0, -2).key()),
                parts.stream().map(StatePart::key).toList());
        assertEquals(List.of("block:3,0,0", "block:7,0,0"), parts.getFirst().frames().stream()
                .map(frame -> new String(frame.payload().toByteArray(), StandardCharsets.UTF_8)).toList());
    }

    @Test
    void acceptsADeltaOnlyCheckpointDescriptorWithoutGenerator() {
        TestDefinition deltaOnly = new TestDefinition(
                70, "minecraft:test_delta_only", null, false, true, true);
        PacketRegistry registry = PacketRegistry.of(List.of(deltaOnly.descriptor()));

        CheckpointAssembler assembler = new CheckpointAssembler(
                registry,
                new ClientboundPacketDefinitionCatalog<>(List.of(deltaOnly)),
                source(snapshot(List.of()), CheckpointCoverage.of()),
                CheckpointAssemblerTest::encode,
                Runnable::run);

        BarrierCheckpointResult capture = assembler.capture(request()).toCompletableFuture().join();
        assertEquals(List.of(), frames(capture, new TrackTarget.World(WORLD)));
    }

    @Test
    void ordersTargetKeysByTheirNumbers() {
        assertTrue(CheckpointAssembler.compareTargetKeys("entity:9", "entity:10") < 0);
        assertTrue(CheckpointAssembler.compareTargetKeys("chunk:-1,2", "chunk:0,2") < 0);
        assertTrue(CheckpointAssembler.compareTargetKeys("chunk:0,0", "entity:0") < 0);
    }

    private static CheckpointAssembler assembler(CheckpointSnapshot snapshot, CheckpointCodec codec) {
        List<TestDefinition> definitions = List.of(CHUNK, PLAYER_INFO, SPAWN, SOUND);
        return new CheckpointAssembler(
                PacketRegistry.of(definitions.stream().map(TestDefinition::descriptor).toList()),
                new ClientboundPacketDefinitionCatalog<>(definitions),
                source(snapshot, coverage(CHUNK, PLAYER_INFO, SPAWN)),
                codec,
                Runnable::run);
    }

    private static SnapshotSource source(CheckpointSnapshot snapshot, CheckpointCoverage coverage) {
        return new SnapshotSource() {
            @Override
            public CompletionStage<CheckpointSnapshot> snapshot(BarrierCheckpointRequest request) {
                return CompletableFuture.completedFuture(snapshot);
            }

            @Override
            public CheckpointCoverage coverage() {
                return coverage;
            }
        };
    }

    private static CheckpointCoverage coverage(TestDefinition... definitions) {
        return new CheckpointCoverage(java.util.Arrays.stream(definitions)
                .map(TestDefinition::identifier)
                .collect(java.util.stream.Collectors.toSet()));
    }

    private static EncodedPacket encode(PacketBlueprint blueprint) {
        return encode(blueprint, List.of(CHUNK, PLAYER_INFO, SPAWN, SOUND).stream()
                .filter(definition -> definition.typeName().equals(blueprint.descriptorTypeName()))
                .findFirst().orElseThrow());
    }

    private static EncodedPacket encode(PacketBlueprint blueprint, TestDefinition definition) {
        return new EncodedPacket(
                blueprint.descriptorTypeName(), PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND,
                definition.packetId, blueprint.family(), blueprint.worldKey(), blueprint.targetKey(),
                PacketPayload.copyOf(blueprint.targetKey().getBytes(StandardCharsets.UTF_8)));
    }

    private static PacketBlueprint blueprint(TestDefinition definition, String target) {
        return new PacketBlueprint(
                definition.typeName(),
                definition.checkpointFamily().orElse(PacketCheckpointFamily.GLOBAL_STATE),
                WORLD,
                target,
                new Object());
    }

    private static final CapturePoint POINT = new CapturePoint(1L, 7L, 0);

    private static CheckpointSnapshot snapshot(List<PacketBlueprint> packets) {
        return new CheckpointSnapshot(POINT, POINT,
                List.of(new Contribution(new TrackTarget.World(WORLD), new ScenePackets(packets))));
    }

    private static List<RawPacketFrame> frames(BarrierCheckpointResult capture, TrackTarget target) {
        return capture.contributions().stream()
                .filter(contribution -> contribution.target().equals(target))
                .flatMap(contribution -> contribution.state().stream())
                .flatMap(part -> part.frames().stream())
                .toList();
    }

    private static BarrierCheckpointRequest request() {
        return new BarrierCheckpointRequest(
                Coverage.NOTHING, ChunkLoadingPolicy.LOADED_ONLY, List.of(new CheckpointTask.Worlds()));
    }

    /** A definition with nothing but its checkpoint family and placement. */
    private static class TestDefinition extends ClientboundPacketDefinition<Object> {
        /** The ID the server of this test gives the packet. */
        private final int packetId;
        private final PacketCheckpointFamily family;
        private final boolean worldWide;
        private final boolean checkpointRelevant;

        private TestDefinition(
                int packetId, String identifier, PacketCheckpointFamily family, boolean worldWide,
                boolean checkpointRelevant) {
            this(packetId, identifier, family, worldWide, checkpointRelevant, false);
        }

        private TestDefinition(
                int packetId, String identifier, PacketCheckpointFamily family, boolean worldWide,
                boolean checkpointRelevant, boolean deltaOnly) {
            super(identifier, checkpointRelevant
                    ? (deltaOnly
                            ? PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE).deltaOnly()
                            : PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE))
                    : PacketClassification.ephemeral(PacketDescriptor.PlaybackScope.SAFE));
            this.packetId = packetId;
            this.family = family;
            this.worldWide = worldWide;
            this.checkpointRelevant = checkpointRelevant;
        }

        @Override
        public Optional<PacketCheckpointFamily> checkpointFamily() {
            return Optional.ofNullable(family);
        }

        @Override
        public SceneTrack sceneTrack() {
            return worldWide ? SceneTrack.GLOBAL : SceneTrack.WORLD;
        }

        @Override
        public PacketDistribution distribution() {
            return PacketDistribution.BROADCAST;
        }

        PacketDescriptor descriptor() {
            return new PacketDescriptor(typeName(), PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND,
                    packetId, checkpointRelevant ? PacketDisposition.STATEFUL : PacketDisposition.EPHEMERAL,
                    true, true, checkpointRelevant, "test/" + typeName(), PacketDescriptor.PlaybackScope.SAFE);
        }
    }
}
