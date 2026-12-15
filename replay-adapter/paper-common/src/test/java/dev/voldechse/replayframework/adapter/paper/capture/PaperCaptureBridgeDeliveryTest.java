package dev.voldechse.replayframework.adapter.paper.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.CaptureDelivery;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.TrackRoute;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.paper.argus.AmbientValue;
import dev.voldechse.replayframework.adapter.paper.argus.Argus;
import dev.voldechse.replayframework.adapter.paper.argus.ArgusEye;
import dev.voldechse.replayframework.adapter.paper.argus.ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.argus.BlockSample;
import dev.voldechse.replayframework.adapter.paper.argus.EyeSpec;
import dev.voldechse.replayframework.adapter.paper.argus.PlayerAnchor;
import dev.voldechse.replayframework.adapter.paper.argus.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDelivery;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.format.PacketPhase;
import io.netty.channel.Channel;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

class PaperCaptureBridgeDeliveryTest {

    private static final int PACKET_ID = 42;
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void earCopyBeforeHookBecomesOneAuthoritativeScenePacket() throws Exception {
        DeliveryHooks hooks = new DeliveryHooks();
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        seedPlayers(bridge, hooks, 20L);
        seedWorlds(bridge);

        capture(bridge, hooks, ALEX, "sound");
        assertTrue(sink.packets.isEmpty());

        hooks.tick = 21L;
        capture(bridge, hooks, STEVE, "sound");
        assertTrue(sink.packets.isEmpty());

        publishSent(bridge, "minecraft:overworld", "sound");
        assertEquals(1, sink.packets.size());
        CaptureBridge.CapturePacket scene = sink.packets.getFirst();
        assertEquals(dev.voldechse.replayframework.adapter.CaptureOrigin.SERVER_SENDS,
                scene.context().origin());
        assertEquals(CaptureDelivery.Kind.PUBLIC_SCENE,
                scene.context().delivery().orElseThrow().kind());
        assertEquals(TrackRoute.SCENE, scene.context().route());
        assertEquals(Optional.of("minecraft:overworld"),
                scene.context().world().map(Object::toString));

        capture(bridge, hooks, ALEX, "sound");
        flushDelivery(bridge);
        assertEquals(1, sink.packets.size());
    }

    @Test
    void hookBeforeEarCopiesDropsAllEarCopiesWithinTheWindow() throws Exception {
        DeliveryHooks hooks = new DeliveryHooks();
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        seedPlayers(bridge, hooks, 20L);
        seedWorlds(bridge);

        publishSent(bridge, "minecraft:overworld", "sound");
        hooks.tick = 21L;
        capture(bridge, hooks, ALEX, "sound");
        capture(bridge, hooks, STEVE, "sound");
        hooks.tick = 22L;
        flushDelivery(bridge);

        assertEquals(1, sink.packets.size());
        assertEquals(CaptureDelivery.Kind.PUBLIC_SCENE,
                sink.packets.getFirst().context().delivery().orElseThrow().kind());
    }

    @Test
    void lateEarCopyStaysSuppressedAfterHookAuthorityWithConnectionThreadLag() throws Exception {
        DeliveryHooks hooks = new DeliveryHooks();
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        seedPlayers(bridge, hooks, 20L);
        seedWorlds(bridge);

        publishSent(bridge, "minecraft:overworld", "sound");
        assertEquals(1, sink.packets.size());

        hooks.tick = 23L;
        capture(bridge, hooks, ALEX, "sound");
        flushDelivery(bridge);

        assertEquals(1, sink.packets.size());
    }

    @Test
    void unconfirmedEarCopiesExpireAsPrivateRecipientCopiesAtTheWindowEnd() throws Exception {
        DeliveryHooks hooks = new DeliveryHooks();
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        seedPlayers(bridge, hooks, 20L);
        seedWorlds(bridge);

        capture(bridge, hooks, ALEX, "sound");
        hooks.tick = 21L;
        capture(bridge, hooks, STEVE, "sound");
        flushDelivery(bridge);
        assertTrue(sink.packets.isEmpty());

        hooks.tick = 22L;
        flushDelivery(bridge);
        assertEquals(2, sink.packets.size());
        for (CaptureBridge.CapturePacket packet : sink.packets) {
            CaptureContext context = packet.context();
            assertEquals(dev.voldechse.replayframework.adapter.CaptureOrigin.PLAYER_ONLY,
                    context.origin());
            CaptureDelivery delivery = context.delivery().orElseThrow();
            assertEquals(CaptureDelivery.Kind.PRIVATE_RECIPIENT, delivery.kind());
            assertTrue(delivery.recipient().isPresent());
            assertTrue(delivery.anchor().isPresent());
        }
        assertTrue(sink.packets.stream().allMatch(packet -> packet.serverTick() == 22L));
    }

    @Test
    void checkpointFlushesPendingEventsBeforeItsBarrierInOrder() throws Exception {
        DeliveryHooks hooks = new DeliveryHooks();
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        seedPlayers(bridge, hooks, 20L);
        seedWorlds(bridge);

        capture(bridge, hooks, ALEX, "sound-a");
        capture(bridge, hooks, ALEX, "sound-b");
        assertTrue(sink.packets.isEmpty());

        CheckpointEncoder.CapturePoint barrier = bridge.checkpointCapturePoint();

        assertEquals(2, sink.packets.size());
        assertEquals(2, barrier.sequence());
        assertTrue(sink.packets.get(0).sequence() < sink.packets.get(1).sequence());
        assertTrue(sink.packets.get(1).sequence() < barrier.sequence());
        for (CaptureBridge.CapturePacket packet : sink.packets) {
            assertEquals(20L, packet.serverTick());
            assertTrue(packet.captureTimeNanos() <= barrier.captureTimeNanos());
        }
        assertEquals(0, deliveryAggregator(bridge).openEvents());
    }

    private static void seedPlayers(PaperCaptureBridge bridge, DeliveryHooks hooks, long tick) throws Exception {
        hooks.players = List.of(
                new PlayerAnchor(ALEX, "minecraft:overworld", 1.5, 64.0, 1.5, true, 10),
                new PlayerAnchor(STEVE, "minecraft:overworld", 2.5, 64.0, 2.5, true, 11));
        hooks.tick = tick;
        argus(bridge).tick();
    }

    private static void seedWorlds(PaperCaptureBridge bridge) throws Exception {
        CaptureStateIndex state = captureState(bridge);
        state.world(ALEX, "minecraft:overworld");
        state.world(STEVE, "minecraft:overworld");
    }

    private static JavaPlugin testPlugin() throws Exception {
        Class<?> unsafeType = Class.forName("sun.misc.Unsafe");
        Field unsafeField = unsafeType.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Object unsafe = unsafeField.get(null);
        Method allocateInstance = unsafeType.getMethod("allocateInstance", Class.class);
        return (JavaPlugin) allocateInstance.invoke(unsafe, TestPlugin.class);
    }

    @SuppressWarnings("unchecked")
    private static void installTestState(PaperCaptureBridge bridge, CaptureBridge.PacketSink sink) throws Exception {
        Field stateField = PaperCaptureBridge.class.getDeclaredField("state");
        stateField.setAccessible(true);
        AtomicReference<Object> state = (AtomicReference<Object>) stateField.get(bridge);
        Class<Enum> stateType = (Class<Enum>) state.get().getClass();
        state.set(Enum.valueOf(stateType, "INSTALLED"));

        Field sinkField = PaperCaptureBridge.class.getDeclaredField("sink");
        sinkField.setAccessible(true);
        sinkField.set(bridge, sink);
    }

    private static CaptureStateIndex captureState(PaperCaptureBridge bridge) throws Exception {
        Field field = PaperCaptureBridge.class.getDeclaredField("captureState");
        field.setAccessible(true);
        return (CaptureStateIndex) field.get(bridge);
    }

    private static Argus argus(PaperCaptureBridge bridge) throws Exception {
        Field field = PaperCaptureBridge.class.getDeclaredField("argus");
        field.setAccessible(true);
        return (Argus) field.get(bridge);
    }

    private static DeliveryAggregator deliveryAggregator(PaperCaptureBridge bridge) throws Exception {
        Field field = PaperCaptureBridge.class.getDeclaredField("deliveryAggregator");
        field.setAccessible(true);
        return (DeliveryAggregator) field.get(bridge);
    }

    private static void capture(
            PaperCaptureBridge bridge, DeliveryHooks hooks, UUID playerId, Object message) throws Exception {
        hooks.nextPlayer = new CaptureHooks.ConnectionPlayer(playerId,
                playerId.equals(ALEX) ? "Alex" : "Steve");
        Method capture = PaperCaptureBridge.class.getDeclaredMethod("capture", Channel.class, Object.class);
        capture.setAccessible(true);
        capture.invoke(bridge, null, message);
    }

    private static void publishSent(PaperCaptureBridge bridge, String world, Object packet) throws Exception {
        Method publishSent = PaperCaptureBridge.class.getDeclaredMethod(
                "publishSent", String.class, Object.class);
        publishSent.setAccessible(true);
        publishSent.invoke(bridge, world, packet);
    }

    private static void flushDelivery(PaperCaptureBridge bridge) throws Exception {
        Method flush = PaperCaptureBridge.class.getDeclaredMethod("flushDelivery");
        flush.setAccessible(true);
        flush.invoke(bridge);
    }

    private static final class TestPlugin extends JavaPlugin {
        @Override
        public void onEnable() {
        }

        @Override
        public void onDisable() {
        }
    }

    private static final class CollectingSink implements CaptureBridge.PacketSink {
        private final List<CaptureBridge.CapturePacket> packets = new ArrayList<>();

        @Override
        public void accept(CaptureBridge.CapturePacket packet) {
            packets.add(packet);
        }

        @Override
        public boolean hasActiveSinks() {
            return true;
        }
    }

    private static final class DeliveryHooks implements CaptureHooks {
        private final PacketRegistry registry = PacketRegistry.of(List.of(new PacketDescriptor(
                "play.clientbound.minecraft:test_effect",
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                PACKET_ID,
                PacketDisposition.EPHEMERAL,
                true,
                true,
                false,
                "test-effect",
                PacketDescriptor.PlaybackScope.SAFE)));
        private final ClientboundPacketDefinitionCatalog<Object> definitions =
                new ClientboundPacketDefinitionCatalog<>(List.of(new ClientboundPacketDefinition<>(
                        PACKET_ID,
                        "minecraft:test_effect",
                        PacketClassification.ephemeral(PacketDescriptor.PlaybackScope.SAFE)) {
                    @Override
                    public PacketDelivery packetDelivery() {
                        return PacketDelivery.identicalPayload(CaptureAudience.SERVER_AUTHORITY);
                    }
                }));
        private List<PlayerAnchor> players = List.of();
        private final DeliveryArgusPlatform platform =
                new DeliveryArgusPlatform(() -> players);
        private long tick;
        private CaptureHooks.ConnectionPlayer nextPlayer =
                new CaptureHooks.ConnectionPlayer(ALEX, "Alex");

        @Override
        public PacketRegistry registry() {
            return registry;
        }

        @Override
        public ClientboundPacketDefinitionCatalog<?> definitions() {
            return definitions;
        }

        @Override
        public ArgusPlatform argus() {
            return platform;
        }

        @Override
        public long serverTick() {
            return tick;
        }

        @Override
        public Channel channel(Player player) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ConnectionPlayer> player(Channel channel) {
            return Optional.of(nextPlayer);
        }

        @Override
        public List<Object> unbundle(Object message) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<PacketCodec.EncodedPacket> encodeSent(Channel channel, Object message) {
            return Optional.of(encoded(message));
        }

        @Override
        public Optional<PacketCodec.EncodedPacket> encodeObserved(Object packet) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PacketCodec.EncodedPacket encodeState(Object packet) {
            return encoded(packet);
        }

        private static PacketCodec.EncodedPacket encoded(Object message) {
            return new PacketCodec.EncodedPacket(
                    PacketPhase.PLAY,
                    PacketDescriptor.Direction.CLIENTBOUND,
                    PACKET_ID,
                    message.toString().getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public void watchConnections(Consumer<Channel> action) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void stopWatchingConnections() {
            throw new UnsupportedOperationException();
        }

        @Override
        public String dimensionKey(Object dimension) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String levelKey(Object level) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object blockDestruction(int breakerId, Object position, int progress) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object bossBarRemove(UUID barId) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class DeliveryArgusPlatform implements ArgusPlatform {
        private final java.util.function.Supplier<List<PlayerAnchor>> players;

        private DeliveryArgusPlatform(java.util.function.Supplier<List<PlayerAnchor>> players) {
            this.players = players;
        }

        @Override
        public ArgusEye openEye(EyeSpec spec, Consumer<Object> packets) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Object> unbundle(Object packet) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ClientboundPacketDefinition<?>> definition(Object packet) {
            throw new UnsupportedOperationException();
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
            throw new UnsupportedOperationException();
        }

        @Override
        public List<AmbientValue<?>> ambient(String world) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<PlayerAnchor> players() {
            return players.get();
        }

        @Override
        public Object removePlayerInfo(List<UUID> players) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<SubjectSample> subjects(
                String world, Collection<CuboidRegion> areas, SubjectSample.Cadence cadence) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<List<BlockSample>> blockStates(String world, int chunkX, int chunkZ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object blockStateRemoved(BlockPosition position) {
            throw new UnsupportedOperationException();
        }
    }
}
