package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RecipientCopies;
import dev.voldechse.replayframework.format.PacketPayload;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.ChatTypeDecoration;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FilterMask;
import net.minecraft.network.chat.LastSeenMessages;
import net.minecraft.network.chat.SignedMessageBody;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Pins how every recorded player-only packet of 26.3 recognizes the copies
 * several players received, and checks the identities of the packets the
 * server builds per recipient.
 */
class RecipientCopiesTest {

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void everyRecordedPlayerOnlyPacketDeclaresItsCopies() {
        Map<String, String> declared = new TreeMap<>();
        for (ClientboundPacketDefinition<?> definition : Paper26_3ClientboundPacketCatalog.catalog().definitions()) {
            if (definition.recordedFromPlayers()) {
                declared.put(definition.typeName().substring("play.clientbound.minecraft:".length()),
                        definition.recipientCopies().toString());
            }
        }

        Map<String, String> expected = new TreeMap<>();
        for (String sent : new String[] {
                "block_destruction", "block_event", "explode", "level_event", "level_particles", "sound",
                "sound_entity"}) {
            expected.put(sent, "sent by the server");
        }
        for (String toAll : new String[] {"disguised_chat", "system_chat"}) {
            expected.put(toAll, "identical payload to all players");
        }
        expected.put("player_chat", "to all players, keyed by ClientboundPlayerChatPacket");
        expected.put("stop_sound", "private view");
        expected.put("custom_payload", "private view");
        for (String scene : new String[] {
                "map_item_data", "reset_score", "set_display_objective", "set_objective", "set_player_team", "set_score",
                "boss_event", "game_event", "initialize_border", "player_info_remove", "player_info_update",
                "set_border_center", "set_border_lerp_size", "set_border_size", "set_border_warning_delay",
                "set_border_warning_distance", "set_default_spawn_position", "set_time", "ticking_state", "ticking_step"}) {
            expected.put(scene, "delivered by the scene");
        }

        assertEquals(expected, declared);
    }

    @Test
    void playerChatCopiesDifferOnlyInTheirRecipientIndex() {
        RecipientCopies copies = copies("player_chat");
        UUID sender = UUID.randomUUID();
        Instant sent = Instant.ofEpochSecond(1_000);

        Object alex = identity(copies, chat(0, sender, 4, "hello", sent));
        Object steve = identity(copies, chat(17, sender, 4, "hello", sent));
        Object next = identity(copies, chat(1, sender, 5, "hello", sent.plusSeconds(1)));

        assertEquals(alex, steve);
        assertNotEquals(alex, next);
    }

    @Test
    void thePlayerChatTypeTellsTheSidesOfAWhisperApart() {
        RecipientCopies copies = copies("player_chat");
        UUID sender = UUID.randomUUID();
        Instant sent = Instant.ofEpochSecond(1_000);

        Object incoming = identity(copies, chat(0, sender, 4, "psst", sent, "commands.message.display.incoming"));
        Object outgoing = identity(copies, chat(1, sender, 4, "psst", sent, "commands.message.display.outgoing"));

        assertNotEquals(incoming, outgoing);
    }

    private static RecipientCopies copies(String packet) {
        return Paper26_3ClientboundPacketCatalog.catalog()
                .require("play.clientbound.minecraft:" + packet)
                .recipientCopies();
    }

    private static Object identity(RecipientCopies copies, Object packet) {
        return copies.identity(packet, PacketPayload.copyOf(new byte[0])).orElseThrow();
    }

    private static ClientboundPlayerChatPacket chat(
            int globalIndex, UUID sender, int index, String content, Instant sent) {
        return chat(globalIndex, sender, index, content, sent, "chat.type.text");
    }

    private static ClientboundPlayerChatPacket chat(
            int globalIndex, UUID sender, int index, String content, Instant sent, String translationKey) {
        ChatType type = new ChatType(
                ChatTypeDecoration.withSender(translationKey),
                ChatTypeDecoration.withSender("chat.type.text.narrate"));
        return new ClientboundPlayerChatPacket(
                globalIndex, sender, index, Optional.empty(),
                new SignedMessageBody.Packed(content, sent, 7L, LastSeenMessages.Packed.EMPTY),
                Optional.empty(), FilterMask.PASS_THROUGH,
                new ChatType.Bound(Holder.direct(type), Component.literal("Alex"), Optional.empty()));
    }
}
