package dev.voldechse.replayframework.adapter.paper.packet.clientbound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ClientboundPacketDefinitionCatalogTest {

    @Test
    void keepsOneExplicitDefinitionPerType() {
        var definition = declared(
                "minecraft:block_update",
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE));
        var catalog = new ClientboundPacketDefinitionCatalog<>(java.util.List.of(definition));

        assertEquals(definition, catalog.require("play.clientbound.minecraft:block_update"));
        assertTrue(catalog.find("play.clientbound.minecraft:block_event").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new ClientboundPacketDefinitionCatalog<>(
                java.util.List.of(definition, definition)));
    }

    @Test
    void rebuildingDefinitionOwnsReadRewriteRebuildAndValidatedEncode() {
        var definition = new RebuildingPacketDefinition<Object, String, Integer>(
                "minecraft:block_update",
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE),
                String.class) {
            @Override
            protected Integer read(String packet) {
                return packet.length();
            }

            @Override
            protected ValueRewriteResult<Integer> rewrite(Integer value, Object context) {
                return ValueRewriteResult.send(value + 1);
            }

            @Override
            protected String rebuild(Integer value) {
                return "x".repeat(value);
            }
        };
        PacketDescriptor descriptor = descriptor(
                "minecraft:block_update", PacketDescriptor.PlaybackScope.SAFE);
        AtomicInteger decodes = new AtomicInteger();
        PacketCodec<Object> codec = codec(decodes);

        PacketRewriteResult result = definition.handlePlayback(
                frame(descriptor), descriptor, codec, new Object());
        PacketCodec.EncodedPacket encoded = definition.encode(
                result.packet().orElseThrow(), descriptor, codec);

        assertEquals("xxxx", result.packet().orElseThrow());
        assertEquals(1, decodes.get());
        assertEquals(descriptor.packetId(), encoded.packetId());
    }

    @Test
    void rejectsAPlayerOnlyDefinitionWithoutDeclaredRecipientCopies() {
        var undeclared = new ClientboundPacketDefinition<Object>(
                "minecraft:sound", PacketClassification.ephemeral(PacketDescriptor.PlaybackScope.SAFE)) {
        };

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> new ClientboundPacketDefinitionCatalog<>(java.util.List.of(undeclared)));
        assertTrue(failure.getMessage().contains("play.clientbound.minecraft:sound"));
    }

    @Test
    void viewerLocalDefinitionsNeedNoRecipientCopies() {
        var local = SimplePacketDefinition.viewerState("set_camera");

        assertEquals(1, new ClientboundPacketDefinitionCatalog<>(java.util.List.of(local))
                .definitions().size());
    }

    @Test
    void onlyCopiesOfChatNameAnEvent() {
        PacketPayload payload = PacketPayload.copyOf(new byte[] {1, 2});
        for (RecipientCopies dropped : new RecipientCopies[] {
                RecipientCopies.sentByServer(), RecipientCopies.deliveredByScene(), RecipientCopies.privateView()}) {
            assertTrue(dropped.identity("packet", payload).isEmpty());
            assertTrue(dropped.declared());
        }
        assertTrue(RecipientCopies.sentByServer().fromServer());
        assertFalse(RecipientCopies.deliveredByScene().fromServer());
        assertFalse(RecipientCopies.undeclared().declared());

        assertEquals(
                RecipientCopies.deliveredToAllPlayers().identity("a", payload),
                RecipientCopies.deliveredToAllPlayers().identity("b", PacketPayload.copyOf(new byte[] {1, 2})));
        assertNotEquals(
                RecipientCopies.deliveredToAllPlayers().identity("a", payload),
                RecipientCopies.deliveredToAllPlayers().identity("a", PacketPayload.copyOf(new byte[] {1, 3})));

        RecipientCopies byLength = RecipientCopies.deliveredToAllPlayers(String.class, String::length);
        assertEquals(
                byLength.identity("abc", payload),
                byLength.identity("xyz", PacketPayload.copyOf(new byte[] {2})));
        assertThrows(IncompatibleAdapterException.class, () -> byLength.identity(7, payload));
    }

    private static ClientboundPacketDefinition<Object> declared(
            String identifier, PacketClassification classification) {
        return new ClientboundPacketDefinition<>(identifier, classification) {
            @Override
            public RecipientCopies recipientCopies() {
                return RecipientCopies.deliveredByScene();
            }
        };
    }

    private static PacketDescriptor descriptor(
            String identifier,
            PacketDescriptor.PlaybackScope scope) {
        return new PacketDescriptor(
                "play.clientbound." + identifier,
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                7,
                PacketDisposition.STATEFUL,
                true,
                true,
                scope != PacketDescriptor.PlaybackScope.VIEWER_LOCAL,
                "test/" + identifier,
                scope);
    }

    private static RawPacketFrame frame(PacketDescriptor descriptor) {
        return RawPacketFrame.untimed(descriptor.packetId(), PacketPayload.copyOf(new byte[] {1}));
    }

    private static PacketCodec<Object> codec(AtomicInteger decodes) {
        return new PacketCodec<>() {
            @Override
            public EncodedPacket encode(Object packet) {
                return new EncodedPacket(
                        PacketPhase.PLAY,
                        PacketDescriptor.Direction.CLIENTBOUND,
                        7,
                        PacketPayload.copyOf(packet.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            }

            @Override
            public Object decode(RawPacketFrame frame) {
                decodes.incrementAndGet();
                return "abc";
            }
        };
    }
}
