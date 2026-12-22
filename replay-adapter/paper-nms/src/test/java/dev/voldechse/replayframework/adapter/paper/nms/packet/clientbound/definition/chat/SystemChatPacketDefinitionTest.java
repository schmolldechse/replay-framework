package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.capture.CaptureContext;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.adapter.paper.nms.capture.NmsCaptureTestState;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.NmsClientboundPacketCatalog;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.PlayPackets;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class SystemChatPacketDefinitionTest {

    private static final int PACKET_ID = PlayPackets.id(SystemChatPacketDefinition.IDENTIFIER);
    private static final String TYPE_NAME = "play.clientbound.minecraft:system_chat";
    private static final UUID OBSERVER_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SESSION_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000002");

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void classifiesSystemChatAsConfigurableCaptureAndSafePlayback() {
        var definition = new SystemChatPacketDefinition();

        assertEquals("minecraft:system_chat", SystemChatPacketDefinition.IDENTIFIER);
        assertEquals(TYPE_NAME, definition.typeName());
        assertEquals(PacketDisposition.CONFIGURABLE, definition.classification().disposition());
        assertTrue(definition.captureDisposition().captures());
        assertTrue(definition.classification().replayable());
        assertFalse(definition.classification().checkpointRelevant());
        assertEquals(
                PacketDescriptor.PlaybackScope.SAFE,
                definition.classification().playbackScope());
    }

    @Test
    void registersExactlyOnceInChatDomainCatalogAndPaperRegistry() {
        var domainMatches = ChatPacketDefinitions.definitions().stream()
                .filter(definition -> TYPE_NAME.equals(definition.typeName()))
                .toList();
        var catalogMatches = NmsClientboundPacketCatalog.catalog().definitions().stream()
                .filter(definition -> TYPE_NAME.equals(definition.typeName()))
                .toList();

        assertEquals(1, domainMatches.size());
        assertInstanceOf(SystemChatPacketDefinition.class, domainMatches.getFirst());
        assertEquals(1, catalogMatches.size());
        assertInstanceOf(SystemChatPacketDefinition.class, catalogMatches.getFirst());

        var descriptor = NmsPacketRegistry.discover(new NmsAdapterVersion())
                .find(PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, PACKET_ID)
                .orElseThrow();
        assertEquals(TYPE_NAME, descriptor.typeName());
        assertEquals(PacketDisposition.CONFIGURABLE, descriptor.disposition());
        assertTrue(descriptor.capturedFromTraffic());
        assertTrue(descriptor.replayable());
        assertFalse(descriptor.checkpointRelevant());
        assertEquals(PacketDescriptor.PlaybackScope.SAFE, descriptor.playbackScope());
        assertTrue(NmsClientboundPacketCatalog.catalog().find(TYPE_NAME).isPresent());
    }

    @Test
    void replaysServerBroadcastsUnchanged() {
        var definition = new SystemChatPacketDefinition();
        ClientboundSystemChatPacket death = new ClientboundSystemChatPacket(
                Component.translatable("death.attack.fall", "Alex"), false);

        PacketRewriteResult result = definition.rewrite(death, descriptor(), rewriter());

        assertEquals(PacketRewriteResult.Decision.SEND, result.decision());
        assertEquals(Optional.of(death), result.packet());
    }

    @Test
    void doesNotRecordTheActionBarOfOnePlayer() {
        var definition = new SystemChatPacketDefinition();
        var state = NmsCaptureTestState.create();
        ClientboundSystemChatPacket overlay = new ClientboundSystemChatPacket(
                Component.translatable("death.attack.fall", "Alex"), true);
        ClientboundSystemChatPacket plugin = new ClientboundSystemChatPacket(
                Component.literal("Recording started"), false);

        assertTrue(definition.suppressesRecipientState(overlay, state, 0L, null));
        assertFalse(definition.suppressesRecipientState(plugin, state, 0L, null));
    }

    @Test
    void isChatOnlyWhenEveryPlayerReceivedIt() {
        var definition = new SystemChatPacketDefinition();

        assertEquals("identical payload to all players", definition.recipientCopies().toString());
        assertEquals(SceneTrack.GLOBAL, definition.sceneTrack());
    }

    @Test
    void recordsServerBroadcastsOnceForTheWholeWorld() {
        var definition = new SystemChatPacketDefinition();
        ClientboundSystemChatPacket joined = new ClientboundSystemChatPacket(
                Component.translatable("multiplayer.player.joined", "Alex"), false);

        assertFalse(definition.suppressesRecipientState(
                joined, NmsCaptureTestState.create(), 0L, null));
        assertEquals(SceneTrack.GLOBAL, definition.sceneTrack());
        assertTrue(definition.recipientCopies().identity(joined, PacketPayload.copyOf(new byte[] {1})).isPresent());
    }

    @Test
    void nativeProtocolRoundTripsChatAndActionBarComponentsAndCaptureContext() {
        ProtocolInfo<?> protocol = protocol();
        Component[] components = {
            Component.empty(),
            Component.literal("System: Grüße, 雪, 😀"),
            Component.literal("Maintenance")
                    .withStyle(Style.EMPTY.withColor(ChatFormatting.GOLD).withBold(true))
                    .append(Component.literal(" soon").withStyle(Style.EMPTY.withItalic(true))),
            Component.translatableWithFallback(
                    "replay.system.notice", "Notice: %s", "restart")
        };

        for (Component component : components) {
            for (boolean overlay : new boolean[] {false, true}) {
                ClientboundSystemChatPacket expected = new ClientboundSystemChatPacket(component, overlay);
                ByteBuf encoded = Unpooled.buffer();
                try {
                    encode(protocol, encoded, expected);
                    ByteBuf header = encoded.duplicate();
                    assertEquals(PACKET_ID, VarInt.read(header));

                    ClientboundSystemChatPacket decoded = assertInstanceOf(
                            ClientboundSystemChatPacket.class, decode(protocol, encoded));
                    assertEquals(component, decoded.content());
                    assertEquals(overlay, decoded.overlay());
                    assertFalse(encoded.isReadable());

                    CaptureContext context = new SystemChatPacketDefinition().captureContext(
                            decoded, descriptor(), null,
                            NmsCaptureTestState.create(), 0L);
                    assertEquals(Optional.of(component.getString()), context.normalizedChat());
                    assertEquals(PacketDisposition.CONFIGURABLE, context.disposition());
                } finally {
                    encoded.release();
                }
            }
        }
    }

    private static ProtocolInfo<?> protocol() {
        return GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                RegistryFriendlyByteBuf.decorator(RegistryAccess.EMPTY));
    }

    private static NmsReplayPacketRewriter rewriter() {
        return new NmsReplayPacketRewriter(
                NmsClientboundPacketCatalog.catalog(),
                new PlaybackIdentityContext(OBSERVER_ID, SESSION_ID),
                Set.of(OBSERVER_ID),
                Set.of(999));
    }

    private static PacketDescriptor descriptor() {
        return new PacketDescriptor(
                TYPE_NAME,
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                PACKET_ID,
                PacketDisposition.CONFIGURABLE,
                true,
                true,
                false,
                new NmsAdapterVersion().adapterId() + "/" + TYPE_NAME,
                PacketDescriptor.PlaybackScope.SAFE);
    }

    private static RawPacketFrame frame(byte[] payload) {
        return RawPacketFrame.untimed(PACKET_ID, PacketPayload.copyOf(payload));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void encode(ProtocolInfo<?> protocol, ByteBuf buffer, Packet<?> packet) {
        ((StreamCodec) protocol.codec()).encode(buffer, packet);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Packet<?> decode(ProtocolInfo<?> protocol, ByteBuf buffer) {
        return (Packet<?>) ((StreamCodec) protocol.codec()).decode(buffer);
    }
}
