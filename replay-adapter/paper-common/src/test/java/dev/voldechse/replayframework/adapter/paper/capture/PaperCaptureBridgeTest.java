package dev.voldechse.replayframework.adapter.paper.capture;

import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.paper.argus.AmbientValue;
import dev.voldechse.replayframework.adapter.paper.argus.ArgusEye;
import dev.voldechse.replayframework.adapter.paper.argus.ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.argus.BlockSample;
import dev.voldechse.replayframework.adapter.paper.argus.EyeSpec;
import dev.voldechse.replayframework.adapter.paper.argus.PlayerAnchor;
import dev.voldechse.replayframework.adapter.paper.argus.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import io.netty.channel.Channel;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PaperCaptureBridgeTest {

    @Test
    void doesNotEncodeWithoutAnActiveSink() throws Exception {
        CountingHooks hooks = new CountingHooks();
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        installTestState(bridge, new TestSink(false));

        capture(bridge);

        assertEquals(0, hooks.playerLookups);
        assertEquals(0, hooks.encodes);
    }

    @Test
    void encodesOnceWithAnActiveSink() throws Exception {
        CountingHooks hooks = new CountingHooks();
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        installTestState(bridge, new TestSink(true));

        capture(bridge);

        assertEquals(1, hooks.playerLookups);
        assertEquals(1, hooks.encodes);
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

    private static void capture(PaperCaptureBridge bridge) throws Exception {
        Method capture = PaperCaptureBridge.class.getDeclaredMethod("capture", Channel.class, Object.class);
        capture.setAccessible(true);
        capture.invoke(bridge, null, null);
    }

    private static final class TestPlugin extends JavaPlugin {
        @Override
        public void onEnable() {
        }

        @Override
        public void onDisable() {
        }
    }

    private static final class TestSink implements CaptureBridge.PacketSink {
        private final boolean active;

        private TestSink(boolean active) {
            this.active = active;
        }

        @Override
        public void accept(CaptureBridge.CapturePacket packet) {
        }

        @Override
        public boolean hasActiveSinks() {
            return active;
        }
    }

    private static final class CountingHooks implements CaptureHooks {
        private int playerLookups;
        private int encodes;

        @Override
        public PacketRegistry registry() {
            return PacketRegistry.of(List.of());
        }

        @Override
        public ClientboundPacketDefinitionCatalog<?> definitions() {
            throw new UnsupportedOperationException();
        }

        @Override
        public ArgusPlatform argus() {
            return new UnsupportedArgusPlatform();
        }

        @Override
        public long serverTick() {
            return 0L;
        }

        @Override
        public Channel channel(Player player) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ConnectionPlayer> player(Channel channel) {
            playerLookups++;
            return Optional.of(new ConnectionPlayer(
                    UUID.fromString("00000000-0000-0000-0000-000000000001"), "test"));
        }

        @Override
        public List<Object> unbundle(Object message) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<PacketCodec.EncodedPacket> encodeSent(Channel channel, Object message) {
            encodes++;
            return Optional.empty();
        }

        @Override
        public Optional<PacketCodec.EncodedPacket> encodeObserved(Object packet) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PacketCodec.EncodedPacket encodeState(Object packet) {
            throw new UnsupportedOperationException();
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

    private static final class UnsupportedArgusPlatform implements ArgusPlatform {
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
            throw new UnsupportedOperationException();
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
