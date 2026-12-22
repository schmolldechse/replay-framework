package dev.voldechse.replayframework.adapter.paper.v26_2.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.paper.v26_2.Paper26_2PacketRegistry;
import dev.voldechse.replayframework.adapter.playback.scene.ObserverAnchor;
import dev.voldechse.replayframework.adapter.playback.viewer.PlaybackEmissionMode;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class PlaybackFrameDecisionsTest {

    @Test
    void routesViewerLocalTitleClearingOnlyThroughLivePolicyBoundary() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();
        PacketDescriptor descriptor = registry.find(
                        PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, 14)
                .orElseThrow();
        RawPacketFrame clearTitles = frame(14);

        assertEquals("play.clientbound.minecraft:clear_titles", descriptor.typeName());
        assertEquals(PacketDisposition.STATEFUL, descriptor.disposition());
        assertTrue(descriptor.replayable());
        assertFalse(descriptor.checkpointRelevant());
        assertEquals(
                PacketDescriptor.PlaybackScope.VIEWER_LOCAL,
                descriptor.playbackScope());
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                clearTitles, PlaybackEmissionMode.LIVE, registry));
        assertFalse(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                clearTitles, PlaybackEmissionMode.RECONSTRUCTION, registry));
    }

    @Test
    void routesViewerLocalCommandPacketsOnlyThroughLivePolicyBoundary() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();

        for (int packetId : new int[] {15, 16}) {
            PacketDescriptor descriptor = registry.find(
                            PacketPhase.PLAY,
                            PacketDescriptor.Direction.CLIENTBOUND,
                            packetId)
                    .orElseThrow();
            RawPacketFrame commandPacket = frame(packetId);

            assertEquals(
                    packetId == 15
                            ? PacketDisposition.EPHEMERAL
                            : PacketDisposition.STATEFUL,
                    descriptor.disposition());
            assertTrue(descriptor.replayable());
            assertFalse(descriptor.checkpointRelevant());
            assertEquals(
                    PacketDescriptor.PlaybackScope.VIEWER_LOCAL,
                    descriptor.playbackScope());
            assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                    commandPacket, PlaybackEmissionMode.LIVE, registry));
            assertFalse(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                    commandPacket, PlaybackEmissionMode.RECONSTRUCTION, registry));
        }
    }

    @Test
    void routesViewerLocalContainerPacketsOnlyThroughLivePolicyBoundary() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();

        for (int packetId : new int[] {17, 18, 19, 20}) {
            PacketDescriptor descriptor = registry.find(
                            PacketPhase.PLAY,
                            PacketDescriptor.Direction.CLIENTBOUND,
                            packetId)
                    .orElseThrow();
            RawPacketFrame containerPacket = frame(packetId);

            assertEquals(PacketDisposition.STATEFUL, descriptor.disposition());
            assertTrue(descriptor.replayable());
            assertFalse(descriptor.checkpointRelevant());
            assertEquals(
                    PacketDescriptor.PlaybackScope.VIEWER_LOCAL,
                    descriptor.playbackScope());
            assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                    containerPacket, PlaybackEmissionMode.LIVE, registry));
            assertFalse(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                    containerPacket, PlaybackEmissionMode.RECONSTRUCTION, registry));
        }
    }

    @Test
    void replaysChunkBiomesDuringLivePlaybackAndReconstruction() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();
        PacketDescriptor descriptor = registry.find(
                        PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, 13)
                .orElseThrow();
        RawPacketFrame chunksBiomes = frame(13);

        assertEquals("play.clientbound.minecraft:chunks_biomes", descriptor.typeName());
        assertEquals(PacketDisposition.STATEFUL, descriptor.disposition());
        assertTrue(descriptor.replayable());
        assertTrue(descriptor.checkpointRelevant());
        assertEquals(PacketDescriptor.PlaybackScope.SAFE, descriptor.playbackScope());
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                chunksBiomes, PlaybackEmissionMode.LIVE, registry));
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                chunksBiomes, PlaybackEmissionMode.RECONSTRUCTION, registry));
    }

    @Test
    void aSeekReplaysRelativeEntityMovement() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();
        // move_entity_pos, move_entity_pos_rot, move_entity_rot: a dropped step
        // leaves every later step of the entity at a wrong position.
        for (int packetId : new int[] {0x35, 0x36, 0x38}) {
            PacketDescriptor descriptor = registry.find(
                            PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, packetId)
                    .orElseThrow();
            assertEquals(PacketDisposition.STATEFUL, descriptor.disposition(), descriptor.typeName());
            assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                    frame(packetId), PlaybackEmissionMode.RECONSTRUCTION, registry), descriptor.typeName());
        }
    }

    @Test
    void neverReplaysRecordedConnectionControl() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();

        for (int packetId : new int[] {11, 12, 21}) {
            PacketDescriptor descriptor = registry.find(
                            PacketPhase.PLAY,
                            PacketDescriptor.Direction.CLIENTBOUND,
                            packetId)
                    .orElseThrow();
            RawPacketFrame marker = frame(packetId);

            assertEquals(PacketDisposition.CONTROL, descriptor.disposition());
            assertFalse(descriptor.replayable());
            assertFalse(descriptor.checkpointRelevant());
            assertEquals(PacketDescriptor.PlaybackScope.UNSAFE, descriptor.playbackScope());
            assertFalse(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                    marker, PlaybackEmissionMode.LIVE, registry));
            assertFalse(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                    marker, PlaybackEmissionMode.RECONSTRUCTION, registry));
        }
    }

    @Test
    void routesViewerLocalDifficultyOnlyThroughLivePolicyBoundary() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();
        PacketDescriptor descriptor = registry.find(
                        PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, 10)
                .orElseThrow();
        RawPacketFrame changeDifficulty = frame(10);

        assertEquals("play.clientbound.minecraft:change_difficulty", descriptor.typeName());
        assertTrue(descriptor.replayable());
        assertFalse(descriptor.checkpointRelevant());
        assertEquals(
                PacketDescriptor.PlaybackScope.VIEWER_LOCAL,
                descriptor.playbackScope());
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                changeDifficulty, PlaybackEmissionMode.LIVE, registry));
        assertFalse(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                changeDifficulty, PlaybackEmissionMode.RECONSTRUCTION, registry));
    }

    @Test
    void replaysBossEventsDuringLivePlaybackAndReconstruction() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();
        PacketDescriptor descriptor = registry.find(
                        PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, 9)
                .orElseThrow();
        RawPacketFrame bossEvent = frame(9);

        assertEquals("play.clientbound.minecraft:boss_event", descriptor.typeName());
        assertTrue(descriptor.replayable());
        assertTrue(descriptor.checkpointRelevant());
        assertEquals(
                PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES,
                descriptor.playbackScope());
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                bossEvent, PlaybackEmissionMode.LIVE, registry));
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                bossEvent, PlaybackEmissionMode.RECONSTRUCTION, registry));
    }

    @Test
    void replaysBlockUpdatesDuringLivePlaybackAndReconstruction() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();
        PacketDescriptor descriptor = registry.find(
                        PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, 8)
                .orElseThrow();
        RawPacketFrame blockUpdate = frame(8);

        assertEquals("play.clientbound.minecraft:block_update", descriptor.typeName());
        assertTrue(descriptor.replayable());
        assertTrue(descriptor.checkpointRelevant());
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                blockUpdate, PlaybackEmissionMode.LIVE, registry));
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                blockUpdate, PlaybackEmissionMode.RECONSTRUCTION, registry));
    }

    @Test
    void replaysBlockEventsOnlyDuringLivePlayback() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();
        PacketDescriptor descriptor = registry.find(
                        PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, 7)
                .orElseThrow();
        RawPacketFrame blockEvent = frame(7);

        assertEquals("play.clientbound.minecraft:block_event", descriptor.typeName());
        assertTrue(descriptor.replayable());
        assertFalse(descriptor.checkpointRelevant());
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                blockEvent, PlaybackEmissionMode.LIVE, registry));
        assertFalse(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                blockEvent, PlaybackEmissionMode.RECONSTRUCTION, registry));
    }

    @Test
    void replaysBlockEntityDataDuringLivePlaybackAndReconstruction() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();
        PacketDescriptor descriptor = registry.find(
                        PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, 6)
                .orElseThrow();
        RawPacketFrame blockEntityData = frame(6);

        assertEquals("play.clientbound.minecraft:block_entity_data", descriptor.typeName());
        assertTrue(descriptor.replayable());
        assertTrue(descriptor.checkpointRelevant());
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                blockEntityData, PlaybackEmissionMode.LIVE, registry));
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                blockEntityData, PlaybackEmissionMode.RECONSTRUCTION, registry));
    }

    @Test
    void replaysBlockDestructionOnlyDuringLivePlayback() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();
        PacketDescriptor descriptor = registry.find(
                        PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, 5)
                .orElseThrow();
        RawPacketFrame blockDestruction = frame(5);

        assertEquals("play.clientbound.minecraft:block_destruction", descriptor.typeName());
        assertTrue(descriptor.replayable());
        assertFalse(descriptor.checkpointRelevant());
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                blockDestruction, PlaybackEmissionMode.LIVE, registry));
        assertFalse(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                blockDestruction, PlaybackEmissionMode.RECONSTRUCTION, registry));
    }

    @Test
    void neverReplaysRecordedBlockChangedAcknowledgements() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        PacketRegistry registry = Paper26_2PacketRegistry.discover();
        PacketDescriptor descriptor = registry.find(
                        PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, 4)
                .orElseThrow();
        RawPacketFrame acknowledgement = frame(4);

        assertEquals("play.clientbound.minecraft:block_changed_ack", descriptor.typeName());
        assertFalse(descriptor.replayable());
        assertFalse(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                acknowledgement, PlaybackEmissionMode.LIVE, registry));
        assertFalse(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                acknowledgement, PlaybackEmissionMode.RECONSTRUCTION, registry));
    }

    @Test
    void reconstructionKeepsDurableStateAndSkipsTransientFrames() {
        PacketRegistry registry = PacketRegistry.of(List.of(
                descriptor(7, PacketDisposition.STATEFUL, true),
                descriptor(8, PacketDisposition.EPHEMERAL, false)));
        RawPacketFrame durable = frame(7);
        RawPacketFrame transientFrame = frame(8);

        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                durable, PlaybackEmissionMode.RECONSTRUCTION, registry));
        assertFalse(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                transientFrame, PlaybackEmissionMode.RECONSTRUCTION, registry));
        assertTrue(dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge.shouldReplay(
                transientFrame, PlaybackEmissionMode.LIVE, registry));
    }

    @Test
    void extractsPlayerFirstObserverAnchorsFromCheckpointEntities() {
        PacketRegistry registry = PacketRegistry.of(List.of(new PacketDescriptor(
                "minecraft:add_entity",
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                7,
                PacketDisposition.STATEFUL,
                true,
                true,
                true,
                "test")));
        PacketCodec<Object> codec = new PacketCodec<>() {
            @Override
            public EncodedPacket encode(Object packet) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Object decode(RawPacketFrame frame) {
                String entityKey = switch (frame.payload().toByteArray()[0]) {
                    case 1 -> "minecraft:player";
                    case 2 -> "minecraft:armor_stand";
                    default -> "minecraft:cow";
                };
                EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(
                        Identifier.parse(entityKey));
                return new ClientboundAddEntityPacket(
                        frame.sequence(),
                        UUID.randomUUID(),
                        frame.sequence() * 10.0D,
                        70.0D,
                        -20.0D,
                        15.0F,
                        30.0F,
                        type,
                        0,
                        Vec3.ZERO,
                        30.0D);
            }
        };
        List<RawPacketFrame> frames = List.of(
                new RawPacketFrame(0L, 0L, 1, 7, PacketPayload.copyOf(new byte[] {0})),
                new RawPacketFrame(0L, 0L, 2, 7, PacketPayload.copyOf(new byte[] {1})),
                new RawPacketFrame(0L, 0L, 3, 7, PacketPayload.copyOf(new byte[] {2})));

        List<ObserverAnchor> anchors = Paper26_2ViewerScene.observerAnchors(
                "minecraft:overworld", frames, registry, codec);

        assertEquals(2, anchors.size());
        assertEquals(ObserverAnchor.Kind.PLAYER, anchors.get(0).kind());
        assertEquals(20.0D, anchors.get(0).x());
        assertEquals(ObserverAnchor.Kind.ENTITY, anchors.get(1).kind());
        assertEquals("minecraft:overworld", anchors.get(1).world());
    }

    private static PacketDescriptor descriptor(
            int packetId,
            PacketDisposition disposition,
            boolean checkpointRelevant) {
        return new PacketDescriptor(
                "minecraft:test_" + packetId,
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                packetId,
                disposition,
                true,
                true,
                checkpointRelevant,
                "test/" + packetId);
    }

    private static RawPacketFrame frame(int packetId) {
        return new RawPacketFrame(0L, 0L, packetId, packetId, PacketPayload.copyOf(new byte[] {1}));
    }
}
