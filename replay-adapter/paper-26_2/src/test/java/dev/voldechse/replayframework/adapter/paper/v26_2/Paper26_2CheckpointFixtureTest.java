package dev.voldechse.replayframework.adapter.paper.v26_2;

import dev.voldechse.replayframework.adapter.paper.v26_2.checkpoint.Paper26_2TestSnapshotSource;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointAssembler;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointCoverage;
import dev.voldechse.replayframework.adapter.paper.checkpoint.SnapshotSource;
import dev.voldechse.replayframework.adapter.paper.v26_2.packet.clientbound.Paper26_2ClientboundPacketCatalog;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.BarrierCheckpointResult;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointAssembler;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot;
import dev.voldechse.replayframework.adapter.paper.checkpoint.EncodedPacket;
import dev.voldechse.replayframework.adapter.paper.checkpoint.PacketBlueprint;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import net.kyori.adventure.key.Key;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class Paper26_2CheckpointFixtureTest {
    @BeforeAll
    static void bootstrapPaperRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        net.minecraft.server.Bootstrap.validate();
    }

    private static final Packet<PacketListener> TEST_PACKET = new Packet<>() {
        @Override
        public PacketType<? extends Packet<PacketListener>> type() {
            throw new UnsupportedOperationException("fixture packet has no wire type");
        }

        @Override
        public void handle(PacketListener listener) {
            throw new UnsupportedOperationException("fixture packet cannot be handled");
        }
    };

    @Test
    void ordersQualifiedEntityTargetsWithStableTotalOrder() {
        DescriptorSpec metadata = descriptor("minecraft:set_entity_data", 6);
        DescriptorSpec attributes = descriptor("minecraft:update_attributes", 7);
        PacketRegistry registry = PacketRegistry.of(List.of(
                metadata.descriptor(),
                attributes.descriptor()));
        Map<String, Integer> packetIds = Map.of(
                metadata.descriptor().typeName(), metadata.packetId(),
                attributes.descriptor().typeName(), attributes.packetId());

        List<PacketBlueprint> packets = new ArrayList<>();
        for (int entityId = 48; entityId >= 1; entityId--) {
            packets.add(blueprint(
                    "minecraft:update_attributes",
                    PacketCheckpointFamily.ENTITY_METADATA,
                    "minecraft:world",
                    "entity:" + entityId + ":attributes"));
            packets.add(blueprint(
                    "minecraft:set_entity_data",
                    PacketCheckpointFamily.ENTITY_METADATA,
                    "minecraft:world",
                    "entity:" + entityId));
        }

        List<String> encodedTargets = new ArrayList<>();
        CheckpointAssembler encoder = new CheckpointAssembler(
                registry,
                Paper26_2ClientboundPacketCatalog.catalog(),
                source(Paper26_2TestSnapshotSource.snapshot(packets), coverage(
                        "minecraft:set_entity_data", "minecraft:update_attributes")),
                blueprint -> {
                    encodedTargets.add(blueprint.targetKey());
                    int packetId = packetIds.get(blueprint.descriptorTypeName());
                    return new EncodedPacket(
                            blueprint.descriptorTypeName(),
                            PacketPhase.PLAY,
                            PacketDescriptor.Direction.CLIENTBOUND,
                            packetId,
                            blueprint.family(),
                            blueprint.worldKey(),
                            blueprint.targetKey(),
                            PacketPayload.copyOf(new byte[]{(byte) packetId}));
                },
                directExecutor());

        BarrierCheckpointResult checkpoint = encoder.capture(
                request())
                .toCompletableFuture().join();

        List<String> expectedTargets = new ArrayList<>();
        for (int entityId = 1; entityId <= 48; entityId++) {
            expectedTargets.add("entity:" + entityId);
            expectedTargets.add("entity:" + entityId + ":attributes");
        }
        assertEquals(expectedTargets, encodedTargets);
        assertEquals(expectedTargets.size(), scene(checkpoint).size());
    }

    @Test
    void ordersGlobalProfilesAndBossBarsBeforeEntitySpawns() {
        DescriptorSpec profile = descriptor("minecraft:player_info_update", 1);
        DescriptorSpec bossBar = descriptor("minecraft:boss_event", 2);
        DescriptorSpec spawn = descriptor("minecraft:add_entity", 3);
        PacketRegistry registry = PacketRegistry.of(List.of(
                profile.descriptor(), bossBar.descriptor(), spawn.descriptor()));
        CheckpointSnapshot snapshot = Paper26_2TestSnapshotSource.snapshot(List.of(
                blueprint("minecraft:add_entity", PacketCheckpointFamily.ENTITY_SPAWN,
                        "minecraft:world", "entity:9"),
                blueprint("minecraft:boss_event", PacketCheckpointFamily.GLOBAL_STATE,
                        "minecraft:world", "bossbar:00000000-0000-0000-0000-00000000000b"),
                blueprint("minecraft:player_info_update", PacketCheckpointFamily.GLOBAL_STATE,
                        "minecraft:world", "players")));
        CheckpointAssembler encoder = new CheckpointAssembler(
                registry,
                Paper26_2ClientboundPacketCatalog.catalog(),
                source(snapshot, coverage(
                        "minecraft:player_info_update",
                        "minecraft:boss_event",
                        "minecraft:add_entity")),
                candidate -> new EncodedPacket(
                        candidate.descriptorTypeName(),
                        PacketPhase.PLAY,
                        PacketDescriptor.Direction.CLIENTBOUND,
                        switch (candidate.descriptorTypeName()) {
                            case "play.clientbound.minecraft:player_info_update" -> 1;
                            case "play.clientbound.minecraft:boss_event" -> 2;
                            default -> 3;
                        },
                        candidate.family(),
                        candidate.worldKey(),
                        candidate.targetKey(),
                        PacketPayload.copyOf(new byte[]{1})),
                directExecutor());

        BarrierCheckpointResult capture = encoder.capture(
                request())
                .toCompletableFuture()
                .join();

        List<RawPacketFrame> frames = scene(capture);
        assertEquals(List.of(
                        "play.clientbound.minecraft:boss_event",
                        "play.clientbound.minecraft:player_info_update",
                        "play.clientbound.minecraft:add_entity"),
                frames.stream().map(frame -> registry.find(
                                PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, frame.packetId())
                        .orElseThrow().typeName()).toList());
        assertEquals(List.of(0, 1, 2), frames.stream().map(RawPacketFrame::sequence).toList());
        assertEquals(Optional.of("minecraft:world"), frames.get(0).world());
        assertEquals(Optional.empty(), frames.get(1).world());
        assertEquals(Optional.of("minecraft:world"), frames.get(2).world());
    }

    @Test
    void encodesAllCheckpointFamiliesInStableOrder(@TempDir Path temporaryDirectory) throws Exception {
        List<DescriptorSpec> specifications = List.of(
                descriptor("minecraft:set_default_spawn_position", 1),
                descriptor("minecraft:level_chunk_with_light", 2),
                descriptor("minecraft:block_entity_data", 3),
                descriptor("minecraft:set_time", 4),
                descriptor("minecraft:add_entity", 5),
                descriptor("minecraft:set_entity_data", 6),
                descriptor("minecraft:set_equipment", 7),
                descriptor("minecraft:set_passengers", 8),
                descriptor("minecraft:update_mob_effect", 9));
        PacketRegistry registry = PacketRegistry.of(
                specifications.stream().map(DescriptorSpec::descriptor).toList());

        Map<String, Integer> packetIds = new HashMap<>();
        for (DescriptorSpec specification : specifications) {
            packetIds.put(specification.descriptor().typeName(), specification.packetId());
        }

        CheckpointSnapshot snapshot =
                Paper26_2TestSnapshotSource.snapshot(
                        new CheckpointEncoder.CapturePoint(150L, 8L, 4),
                        List.of(
                        blueprint("minecraft:update_mob_effect", PacketCheckpointFamily.RUNNING_EFFECT, "minecraft:world", "entity:9"),
                        blueprint("minecraft:set_equipment", PacketCheckpointFamily.EQUIPMENT, "minecraft:world", "entity:9"),
                        blueprint("minecraft:add_entity", PacketCheckpointFamily.ENTITY_SPAWN, "minecraft:world", "entity:9"),
                        blueprint("minecraft:block_entity_data", PacketCheckpointFamily.BLOCK_ENTITY, "minecraft:world", "block:1,64,1"),
                        blueprint("minecraft:set_default_spawn_position", PacketCheckpointFamily.DIMENSION_SPAWN, "minecraft:world", "spawn"),
                        blueprint("minecraft:set_entity_data", PacketCheckpointFamily.ENTITY_METADATA, "minecraft:world", "entity:9"),
                        blueprint("minecraft:set_time", PacketCheckpointFamily.GLOBAL_STATE, "minecraft:world", "time"),
                        blueprint("minecraft:set_passengers", PacketCheckpointFamily.PASSENGERS, "minecraft:world", "entity:9"),
                        blueprint("minecraft:level_chunk_with_light", PacketCheckpointFamily.CHUNK_LIGHT, "minecraft:world", "chunk:0,0")));

        CheckpointAssembler encoder = new CheckpointAssembler(
                registry,
                Paper26_2ClientboundPacketCatalog.catalog(),
                source(snapshot, coverage(
                        "minecraft:set_default_spawn_position",
                        "minecraft:level_chunk_with_light",
                        "minecraft:block_entity_data",
                        "minecraft:set_time",
                        "minecraft:add_entity",
                        "minecraft:set_entity_data",
                        "minecraft:set_equipment",
                        "minecraft:set_passengers",
                        "minecraft:update_mob_effect")),
                blueprint -> new EncodedPacket(
                        blueprint.descriptorTypeName(),
                        PacketPhase.PLAY,
                        PacketDescriptor.Direction.CLIENTBOUND,
                        packetIds.get(blueprint.descriptorTypeName()),
                        blueprint.family(),
                        blueprint.worldKey(),
                        blueprint.targetKey(),
                        PacketPayload.copyOf(new byte[]{(byte) packetIds.get(blueprint.descriptorTypeName()).intValue()})),
                directExecutor());

        BarrierCheckpointResult captured = encoder.capture(
                request())
                .toCompletableFuture().join();
        ReplayCheckpoint checkpoint = new ReplayCheckpoint(0, 0L, scene(captured));

        assertEquals(new CheckpointEncoder.CapturePoint(150L, 8L, 4), captured.closing());
        assertIterableEquals(
                List.of(1, 2, 3, 4, 5, 6, 7, 8, 9),
                scene(captured).stream()
                        .map(RawPacketFrame::packetId)
                        .toList());
        assertIterableEquals(
                java.util.stream.IntStream.range(0, 9).boxed().toList(),
                scene(captured).stream()
                        .map(RawPacketFrame::sequence)
                        .toList());
        assertEquals(
                List.of(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L),
                scene(captured).stream()
                        .map(RawPacketFrame::elapsedNanos)
                        .toList());
        byte[] firstPayload = scene(captured).get(0).payload().toByteArray();
        assertNotSame(firstPayload, scene(captured).get(0).payload());

        assertTrue(scene(captured).stream().allMatch(frame -> frame.serverTick() == 8L));

        RawPacketFrame firstFrame = scene(captured).getFirst();
        TrackSpec track = firstFrame.world().isPresent()
                ? TrackSpec.world(new TrackId(1), firstFrame.world().get(),
                        new dev.voldechse.replayframework.format.track.WorldDimension("minecraft:overworld", -64, 384))
                : TrackSpec.global(new TrackId(0));
        Path checkpointPath = temporaryDirectory.resolve("initial.rfc");
        new ReplayCheckpointWriter(checkpointPath, "paper-26.2", track)
                .write(checkpoint);
        ReplayCheckpoint decoded = new ReplayCheckpointReader().read(checkpointPath, track);
        assertEquals(checkpoint.ordinal(), decoded.ordinal());
        assertEquals(checkpoint.elapsedNanos(), decoded.elapsedNanos());
        assertEquals(scene(captured), decoded.initializationFrames());

        byte[] truncated = Arrays.copyOf(Files.readAllBytes(checkpointPath),
                Files.size(checkpointPath) > 0L ? Math.toIntExact(Files.size(checkpointPath) - 1L) : 0);
        Path truncatedPath = temporaryDirectory.resolve("initial-truncated.rfc");
        Files.write(truncatedPath, truncated);
        assertThrows(CorruptReplayArtifactException.class,
                () -> new ReplayCheckpointReader().read(truncatedPath, track));
    }

    @Test
    void refusesCheckpointRelevantDescriptorWithoutSafeGenerator() {
        PacketRegistry registry = PacketRegistry.of(List.of(
                descriptor("minecraft:block_changed_ack", 12).descriptor()));

        assertThrows(IncompatibleAdapterException.class,
                () -> new CheckpointAssembler(
                        registry,
                        Paper26_2ClientboundPacketCatalog.catalog(),
                        source(Paper26_2TestSnapshotSource.snapshot(List.of()), CheckpointCoverage.of()),
                        ignored -> null,
                        directExecutor()));
    }

    private static BarrierCheckpointRequest request() {
        return new BarrierCheckpointRequest(List.of(
                new CheckpointTask.World("minecraft:world", RecordingScope.builder().build())));
    }

    private static List<RawPacketFrame> scene(BarrierCheckpointResult result) {
        BarrierCheckpointResult.Contribution contribution = result.contributions()
                .get(TrackKey.world("minecraft:world"));
        return ((BarrierCheckpointResult.Scene) contribution).frames();
    }

    private static Executor directExecutor() {
        return Runnable::run;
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

    private static CheckpointCoverage coverage(String... identifiers) {
        return CheckpointCoverage.of(identifiers);
    }

    private static DescriptorSpec descriptor(String typeName, int packetId) {
        return new DescriptorSpec(
                typeName,
                packetId,
                new PacketDescriptor(
                        "play.clientbound." + typeName,
                        PacketPhase.PLAY,
                        PacketDescriptor.Direction.CLIENTBOUND,
                        packetId,
                        PacketDisposition.STATEFUL,
                        true,
                        true,
                        true,
                        "test/" + typeName));
    }

    private static PacketBlueprint blueprint(
            String typeName,
            PacketCheckpointFamily family,
            String worldKey,
            String targetKey) {
        return new PacketBlueprint(
                "play.clientbound." + typeName,
                family,
                worldKey,
                targetKey,
                TEST_PACKET);
    }

    private record DescriptorSpec(String typeName, int packetId, PacketDescriptor descriptor) {
    }
}
