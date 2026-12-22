package dev.voldechse.replayframework.adapter.paper.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.capture.CaptureBridge;
import dev.voldechse.replayframework.adapter.capture.CaptureEvent;
import dev.voldechse.replayframework.adapter.capture.CaptureSubject;
import dev.voldechse.replayframework.adapter.capture.CapturedPacket;
import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.capture.SubjectPresence;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.argus.Argus;
import dev.voldechse.replayframework.adapter.paper.argus.eye.ArgusEye;
import dev.voldechse.replayframework.adapter.paper.argus.eye.EyeSpec;
import dev.voldechse.replayframework.adapter.paper.argus.eye.PlayerAnchor;
import dev.voldechse.replayframework.adapter.paper.argus.platform.ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.argus.platform.BlockSample;
import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.argus.state.StateChange;
import dev.voldechse.replayframework.adapter.paper.argus.value.BossBarRegistry;
import dev.voldechse.replayframework.adapter.paper.argus.value.WatchValue;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientState;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.ObserverOptions;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import io.netty.channel.Channel;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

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
    void aPacketThatCannotBeCapturedFailsTheRunningRecordingsNotTheBridge() throws Exception {
        CountingHooks hooks = new CountingHooks();
        hooks.encodeFailure = new IllegalStateException("one packet is unusual");
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        TestSink sink = new TestSink(true);
        installTestState(bridge, sink);

        capture(bridge);

        assertEquals(1, sink.aborted.size());
        assertTrue(bridge.installed(), "the next recording starts on the same bridge");
        hooks.encodeFailure = null;
        capture(bridge);
        assertEquals(2, hooks.encodes);
        assertEquals(1, sink.aborted.size());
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

    @Test
    void capturesRecipientStateForTheRecordingThatKeepsThePlayer() throws Exception {
        RecipientStateHooks hooks = new RecipientStateHooks(true);
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        UUID keeper = keepThePlayer(bridge);

        capture(bridge);

        assertEquals(2, sink.packets.size());
        SubjectPresence entered = assertInstanceOf(SubjectPresence.class, sink.packets.get(0));
        assertEquals(keeper, entered.observation());
        assertTrue(entered.present());
        assertEquals(TrackSubject.player(RecipientStateHooks.PLAYER_ID), entered.target().subject().subject());
        CapturedPacket captured = assertInstanceOf(CapturedPacket.class, sink.packets.get(1));
        assertEquals(keeper, captured.observation());
        assertEquals(entered.target().key(), captured.target().key());
    }

    @Test
    void recordsNoRecipientStateOfAPlayerNoRecordingKeeps() throws Exception {
        RecipientStateHooks hooks = new RecipientStateHooks(true);
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        captureState(bridge).world(RecipientStateHooks.PLAYER_ID, "minecraft:overworld");
        argus(bridge).tick();

        capture(bridge);

        assertEquals(List.of(), sink.packets);
    }

    @Test
    void stopsRecordingRecipientStateWhenThePlayerLeavesTheRecording() throws Exception {
        RecipientStateHooks hooks = new RecipientStateHooks(true);
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        keepThePlayer(bridge);
        hooks.keeps(false);
        argus(bridge).tick();
        sink.packets.clear();

        capture(bridge);

        assertEquals(List.of(), sink.packets);
    }

    @Test
    void theServerHookIsTheOnlySourceOfASound() throws Exception {
        PublicityHooks hooks = new PublicityHooks();
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        watchTheOverworld(bridge);
        Channel alex = hooks.connect(bridge, PublicityHooks.ALEX);

        capture(bridge, alex, PublicityHooks.SOUND);
        assertEquals(0, sink.packets.size(), "a sound only one player received is not public");

        publishSent(bridge, "minecraft:overworld", PublicityHooks.SOUND);
        capture(bridge, alex, PublicityHooks.SOUND);
        assertEquals(1, sink.packets.size(), "the hook supplies the sound once");
        assertEquals(new TrackTarget.World("minecraft:overworld"), sink.packets.getFirst().target());
    }

    @Test
    void recordsASoundSentToAnEntitysTrackersOnce() throws Exception {
        PublicityHooks hooks = new PublicityHooks();
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        watchTheOverworld(bridge);
        Channel alex = hooks.connect(bridge, PublicityHooks.ALEX);

        invoke(bridge, "publishTrackedSound", new Object(), PublicityHooks.CHAT);
        assertEquals(0, sink.packets.size(), "only sounds are taken from the trackers");

        invoke(bridge, "publishTrackedSound", new Object(), PublicityHooks.SOUND);
        capture(bridge, alex, PublicityHooks.SOUND);
        assertEquals(1, sink.packets.size());
    }

    /** Calls one of the bridge's methods behind the server hook. */
    private static void invoke(PaperCaptureBridge bridge, String name, Object... arguments) throws Exception {
        Class<?>[] types = new Class<?>[arguments.length];
        java.util.Arrays.fill(types, Object.class);
        Method method = PaperCaptureBridge.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        method.invoke(bridge, arguments);
    }

    @Test
    void recordsChatOnceWhenEveryOnlinePlayerReceivedIt() throws Exception {
        PublicityHooks hooks = new PublicityHooks();
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        watchTheOverworld(bridge);
        Channel alex = hooks.connect(bridge, PublicityHooks.ALEX);
        Channel steve = hooks.connect(bridge, PublicityHooks.STEVE);

        capture(bridge, alex, PublicityHooks.CHAT);
        assertEquals(0, sink.packets.size());
        capture(bridge, steve, PublicityHooks.CHAT);

        assertEquals(1, sink.packets.size());
    }

    @Test
    void doesNotRecordChatOnlyASubsetReceived() throws Exception {
        PublicityHooks hooks = new PublicityHooks();
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        watchTheOverworld(bridge);
        Channel alex = hooks.connect(bridge, PublicityHooks.ALEX);
        Channel steve = hooks.connect(bridge, PublicityHooks.STEVE);
        hooks.connect(bridge, PublicityHooks.NOTCH);

        capture(bridge, alex, PublicityHooks.CHAT);
        capture(bridge, steve, PublicityHooks.CHAT);

        assertEquals(0, sink.packets.size());
    }

    @Test
    void doesNotRecordChatWhileOnePlayerIsOnline() throws Exception {
        PublicityHooks hooks = new PublicityHooks();
        PaperCaptureBridge bridge = new PaperCaptureBridge(testPlugin(), hooks);
        CollectingSink sink = new CollectingSink();
        installTestState(bridge, sink);
        watchTheOverworld(bridge);
        Channel alex = hooks.connect(bridge, PublicityHooks.ALEX);

        capture(bridge, alex, PublicityHooks.CHAT);

        assertEquals(0, sink.packets.size());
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

    /** Opens a recording of a region of the overworld; returns its observation. */
    private static UUID watchTheOverworld(PaperCaptureBridge bridge) throws Exception {
        UUID observation = UUID.randomUUID();
        argus(bridge).watch(new SceneObservation.Request(
                observation,
                RecordingScope.builder().addRegion(new CuboidRegion(
                        net.kyori.adventure.key.Key.key("minecraft:overworld"),
                        new BlockPosition(0, 0, 0), new BlockPosition(15, 15, 15))).build(),
                Set.of(),
                ObserverOptions.defaults()));
        return observation;
    }

    /** Opens a recording of a region whose watch keeps the test player; returns its observation. */
    private static UUID keepThePlayer(PaperCaptureBridge bridge) throws Exception {
        UUID observation = watchTheOverworld(bridge);
        captureState(bridge).world(RecipientStateHooks.PLAYER_ID, "minecraft:overworld");
        argus(bridge).tick();
        return observation;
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

    private static void capture(PaperCaptureBridge bridge) throws Exception {
        Method capture = PaperCaptureBridge.class.getDeclaredMethod("capture", Channel.class, Object.class);
        capture.setAccessible(true);
        capture.invoke(bridge, null, new Object());
    }

    private static void capture(PaperCaptureBridge bridge, Channel channel, Object message) throws Exception {
        Method capture = PaperCaptureBridge.class.getDeclaredMethod("capture", Channel.class, Object.class);
        capture.setAccessible(true);
        capture.invoke(bridge, channel, message);
    }

    private static void publishSent(PaperCaptureBridge bridge, String world, Object packet) throws Exception {
        Method publish = PaperCaptureBridge.class.getDeclaredMethod(
                "publishSent", String.class, double.class, double.class, double.class, Object.class, boolean.class);
        publish.setAccessible(true);
        publish.invoke(bridge, world, 10.5, 64.0, -3.25, packet, false);
    }

    @SuppressWarnings("unchecked")
    private static void playerOnline(PaperCaptureBridge bridge, UUID player) throws Exception {
        Field field = PaperCaptureBridge.class.getDeclaredField("onlineConnections");
        field.setAccessible(true);
        ((java.util.Set<UUID>) field.get(bridge)).add(player);
    }

    /**
     * One sound the hook reports and one chat message every connection may
     * receive, with the connections the test lets join.
     */
    private static final class PublicityHooks implements CaptureHooks {
        private static final String SOUND = "sound";
        private static final String CHAT = "chat";
        private static final int SOUND_ID = 7;
        private static final int CHAT_ID = 8;
        private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
        private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-00000000000b");
        private static final UUID NOTCH = UUID.fromString("00000000-0000-0000-0000-00000000000c");

        private final java.util.Map<Channel, UUID> players = new java.util.HashMap<>();
        private final PacketRegistry registry = PacketRegistry.of(List.of(
                descriptor("test_sound", SOUND_ID), descriptor("test_chat", CHAT_ID)));
        private final ClientboundPacketDefinitionCatalog<Object> definitions =
                new ClientboundPacketDefinitionCatalog<>(List.of(
                        definition("minecraft:test_sound", RecipientCopies.sentByServer()),
                        definition("minecraft:test_chat", RecipientCopies.deliveredToAllPlayers())));
        private final ArgusPlatform argus = new TestArgusPlatform(false);

        private static PacketDescriptor descriptor(String name, int id) {
            return new PacketDescriptor(
                    "play.clientbound.minecraft:" + name,
                    PacketPhase.PLAY,
                    PacketDescriptor.Direction.CLIENTBOUND,
                    id,
                    PacketDisposition.EPHEMERAL,
                    true,
                    true,
                    false,
                    name,
                    PacketDescriptor.PlaybackScope.SAFE);
        }

        private static ClientboundPacketDefinition<Object> definition(
                String identifier, RecipientCopies copies) {
            return new ClientboundPacketDefinition<>(
                    identifier, PacketClassification.ephemeral(PacketDescriptor.PlaybackScope.SAFE)) {
                @Override
                public PacketDistribution distribution() {
                    return PacketDistribution.PLAYER_ONLY;
                }

                @Override
                public RecipientCopies recipientCopies() {
                    return copies;
                }
            };
        }

        private Channel connect(PaperCaptureBridge bridge, UUID player) throws Exception {
            Channel channel = new io.netty.channel.embedded.EmbeddedChannel();
            players.put(channel, player);
            playerOnline(bridge, player);
            captureState(bridge).world(player, "minecraft:overworld");
            return channel;
        }

        @Override
        public PacketRegistry registry() {
            return registry;
        }

        @Override
        public ClientboundPacketDefinitionCatalog<?> definitions() {
            return definitions;
        }

        @Override
        public ArgusPlatform argus(BossBarRegistry bossBars) {
            return argus;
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
            return Optional.ofNullable(players.get(channel))
                    .map(id -> new ConnectionPlayer(id, "test"));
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
                    SOUND.equals(message) ? SOUND_ID : CHAT_ID,
                    PacketPayload.copyOf(message.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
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
        public BlockPosition blockPosition(Object position) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<StateChange> stateChange(Object owner, Object position, Object state) {
            return Optional.empty();
        }

        @Override
        public Object blockDestruction(int breakerId, Object position, int progress) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Sent> particles(Object level, Object receivers, Object packet) {
            return Optional.empty();
        }

        @Override
        public Optional<Sent> explosion(Object level, Object explosion, int blocks, Object smallParticles,
                Object largeParticles, Object blockParticles, Object sound, Object source) {
            return Optional.empty();
        }

        @Override
        public Optional<Sent> globalLevelEvent(Object level, int type, Object position, int data) {
            return Optional.empty();
        }

        @Override
        public Optional<Sent> trackedSound(Object entity, Object packet) {
            return SOUND.equals(packet)
                    ? Optional.of(new Sent("minecraft:overworld", 10.5, 64.0, -3.25, packet))
                    : Optional.empty();
        }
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
        public void accept(CaptureEvent packet) {
        }

        @Override
        public boolean hasActiveSinks() {
            return active;
        }

        @Override
        public void abortActive(Throwable cause) {
            aborted.add(cause);
        }

        private final List<Throwable> aborted = new ArrayList<>();
    }

    private static final class CollectingSink implements CaptureBridge.PacketSink {
        private final List<CaptureEvent> packets = new ArrayList<>();

        @Override
        public void accept(CaptureEvent packet) {
            packets.add(packet);
        }

        @Override
        public boolean hasActiveSinks() {
            return true;
        }

        @Override
        public void abortActive(Throwable cause) {
        }
    }

    private static final class CountingHooks implements CaptureHooks {
        private int playerLookups;
        private int encodes;
        private RuntimeException encodeFailure;

        @Override
        public PacketRegistry registry() {
            return PacketRegistry.of(List.of());
        }

        @Override
        public ClientboundPacketDefinitionCatalog<?> definitions() {
            throw new UnsupportedOperationException();
        }

        @Override
        public ArgusPlatform argus(BossBarRegistry bossBars) {
            return new TestArgusPlatform(false);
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
            if (encodeFailure != null) {
                throw encodeFailure;
            }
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
        public BlockPosition blockPosition(Object position) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<StateChange> stateChange(Object owner, Object position, Object state) {
            return Optional.empty();
        }

        @Override
        public Object blockDestruction(int breakerId, Object position, int progress) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Sent> particles(Object level, Object receivers, Object packet) {
            return Optional.empty();
        }

        @Override
        public Optional<Sent> explosion(Object level, Object explosion, int blocks, Object smallParticles,
                Object largeParticles, Object blockParticles, Object sound, Object source) {
            return Optional.empty();
        }

        @Override
        public Optional<Sent> globalLevelEvent(Object level, int type, Object position, int data) {
            return Optional.empty();
        }

        @Override
        public Optional<Sent> trackedSound(Object entity, Object packet) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class RecipientStateHooks implements CaptureHooks {
        private static final int PACKET_ID = 7;
        private static final UUID PLAYER_ID =
                UUID.fromString("00000000-0000-0000-0000-000000000001");

        private final PacketRegistry registry = PacketRegistry.of(List.of(new PacketDescriptor(
                "play.clientbound.minecraft:test",
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                PACKET_ID,
                PacketDisposition.STATEFUL,
                true,
                true,
                false,
                "test",
                PacketDescriptor.PlaybackScope.VIEWER_LOCAL)));
        private final ClientboundPacketDefinitionCatalog<Object> definitions =
                new ClientboundPacketDefinitionCatalog<>(List.of(new ClientboundPacketDefinition<>(
                        "minecraft:test",
                        PacketClassification.stateful(PacketDescriptor.PlaybackScope.VIEWER_LOCAL)) {
                    @Override
                    public PacketDistribution distribution() {
                        return PacketDistribution.PLAYER_ONLY;
                    }

                    @Override
                    public RecipientState recipientState() {
                        return RecipientState.always();
                    }
                }));
        private final ArgusPlatform argus;

        private RecipientStateHooks(boolean keepsPlayer) {
            this.argus = new TestArgusPlatform(keepsPlayer);
        }

        /** Whether the recordings keep the player from now on. */
        private void keeps(boolean keeps) {
            ((TestArgusPlatform) argus).keepsPlayer = keeps;
        }

        @Override
        public PacketRegistry registry() {
            return registry;
        }

        @Override
        public ClientboundPacketDefinitionCatalog<?> definitions() {
            return definitions;
        }

        @Override
        public ArgusPlatform argus(BossBarRegistry bossBars) {
            return argus;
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
            return Optional.of(new ConnectionPlayer(PLAYER_ID, "test"));
        }

        @Override
        public List<Object> unbundle(Object message) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<PacketCodec.EncodedPacket> encodeSent(Channel channel, Object message) {
            return Optional.of(new PacketCodec.EncodedPacket(
                    PacketPhase.PLAY,
                    PacketDescriptor.Direction.CLIENTBOUND,
                    PACKET_ID,
                    PacketPayload.copyOf(new byte[] {1})));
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
        public BlockPosition blockPosition(Object position) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<StateChange> stateChange(Object owner, Object position, Object state) {
            return Optional.empty();
        }

        @Override
        public Object blockDestruction(int breakerId, Object position, int progress) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Sent> particles(Object level, Object receivers, Object packet) {
            return Optional.empty();
        }

        @Override
        public Optional<Sent> explosion(Object level, Object explosion, int blocks, Object smallParticles,
                Object largeParticles, Object blockParticles, Object sound, Object source) {
            return Optional.empty();
        }

        @Override
        public Optional<Sent> globalLevelEvent(Object level, int type, Object position, int data) {
            return Optional.empty();
        }

        @Override
        public Optional<Sent> trackedSound(Object entity, Object packet) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class TestArgusPlatform implements ArgusPlatform {
        private volatile boolean keepsPlayer;

        private TestArgusPlatform(boolean keepsPlayer) {
            this.keepsPlayer = keepsPlayer;
        }

        @Override
        public ArgusEye openEye(EyeSpec spec, Consumer<Object> packets) {
            return new ArgusEye() {
                @Override
                public void tick() {
                }

                @Override
                public void moveTo(double x, double y, double z) {
                }

                @Override
                public void close() {
                }
            };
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
            return 128;
        }

        @Override
        public List<WatchValue<?>> worldValues(String world, java.util.function.Supplier<Coverage> coverage) {
            return List.of();
        }

        @Override
        public List<WatchValue<?>> serverValues(
                java.util.function.Supplier<Coverage> coverage,
                ScoreboardSource scoreboard) {
            return List.of();
        }

        @Override
        public List<PlayerAnchor> players() {
            return List.of();
        }

        @Override
        public List<SubjectSample> subjects(
                String world, Collection<Coverage.Area> areas, java.util.function.Predicate<Object> changed) {
            if (!keepsPlayer) {
                return List.of();
            }
            CaptureSubject player = new CaptureSubject(
                    TrackSubject.player(RecipientStateHooks.PLAYER_ID), "test");
            return List.of(new SubjectSample(player, true, () -> 1L, () -> List::of));
        }

        @Override
        public Optional<List<BlockSample>> blockStates(String world, int chunkX, int chunkZ) {
            return Optional.empty();
        }

        @Override
        public Optional<BlockSample> blockState(String world, BlockPosition position) {
            return Optional.empty();
        }

        @Override
        public boolean chunkLoaded(String world, int chunkX, int chunkZ) {
            return false;
        }

        @Override
        public Object blockStateRemoved(BlockPosition position) {
            throw new UnsupportedOperationException();
        }
    }
}
