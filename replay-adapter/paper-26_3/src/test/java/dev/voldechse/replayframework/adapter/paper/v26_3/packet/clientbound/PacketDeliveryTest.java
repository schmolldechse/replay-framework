package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDelivery;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.ChatTypeDecoration;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FilterMask;
import net.minecraft.network.chat.LastSeenMessages;
import net.minecraft.network.chat.SignedMessageBody;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Pins the delivery declaration of every recorded player-only packet of 26.3
 * and checks the audiences and identities of packets built per recipient.
 */
class PacketDeliveryTest {

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void everyRecordedPlayerOnlyPacketDeclaresItsDelivery() {
        Map<String, String> declared = new TreeMap<>();
        for (ClientboundPacketDefinition<?> definition : Paper26_3ClientboundPacketCatalog.catalog().definitions()) {
            if (definition.recordedFromPlayers()) {
                assertTrue(definition.packetDelivery().declared(), definition.typeName());
                declared.put(definition.typeName().substring("play.clientbound.minecraft:".length()),
                        definition.packetDelivery().toString());
            }
        }

        Map<String, String> expected = new TreeMap<>();
        for (String identical : new String[] {
                "block_destruction", "block_event", "boss_event", "clear_titles",
                "disguised_chat", "level_particles", "player_info_remove",
                "player_info_update", "set_action_bar_text", "set_subtitle_text",
                "set_title_text", "set_titles_animation", "sound", "sound_entity",
                "stop_sound", "system_chat"}) {
            expected.put(identical, "identical payload");
        }
        expected.put("explode", "keyed by ClientboundExplodePacket");
        expected.put("level_event", "keyed by ClientboundLevelEventPacket");
        expected.put("player_chat", "keyed by ClientboundPlayerChatPacket");
        expected.put("remove_mob_effect", "keyed by ClientboundRemoveMobEffectPacket");
        expected.put("update_mob_effect", "keyed by ClientboundUpdateMobEffectPacket");
        expected.put("game_event", "delivered by the scene");
        expected.put("initialize_border", "delivered by the scene");
        expected.put("set_border_center", "delivered by the scene");
        expected.put("set_border_lerp_size", "delivered by the scene");
        expected.put("set_border_size", "delivered by the scene");
        expected.put("set_border_warning_delay", "delivered by the scene");
        expected.put("set_border_warning_distance", "delivered by the scene");
        expected.put("set_default_spawn_position", "delivered by the scene");
        expected.put("set_time", "delivered by the scene");

        assertEquals(expected, declared);
    }

    @Test
    void fixedAudiencesMatchTheCapturePolicy() {
        Map<String, CaptureAudience> expected = Map.ofEntries(
                Map.entry("block_destruction", CaptureAudience.SERVER_AUTHORITY),
                Map.entry("block_event", CaptureAudience.SERVER_AUTHORITY),
                Map.entry("boss_event", CaptureAudience.SHARED_STATE),
                Map.entry("disguised_chat", CaptureAudience.CHAT),
                Map.entry("level_particles", CaptureAudience.EAR_WORLD_MULTI_RECIPIENT),
                Map.entry("player_info_remove", CaptureAudience.SHARED_STATE),
                Map.entry("player_info_update", CaptureAudience.SHARED_STATE),
                Map.entry("sound", CaptureAudience.SERVER_AUTHORITY),
                Map.entry("sound_entity", CaptureAudience.SERVER_AUTHORITY),
                Map.entry("stop_sound", CaptureAudience.RECIPIENT_EFFECT),
                Map.entry("system_chat", CaptureAudience.CHAT),
                Map.entry("clear_titles", CaptureAudience.ANNOUNCEMENT),
                Map.entry("set_action_bar_text", CaptureAudience.ANNOUNCEMENT),
                Map.entry("set_subtitle_text", CaptureAudience.ANNOUNCEMENT),
                Map.entry("set_title_text", CaptureAudience.ANNOUNCEMENT),
                Map.entry("set_titles_animation", CaptureAudience.ANNOUNCEMENT),
                Map.entry("game_event", CaptureAudience.DELIVERED_BY_SCENE),
                Map.entry("initialize_border", CaptureAudience.DELIVERED_BY_SCENE),
                Map.entry("set_border_center", CaptureAudience.DELIVERED_BY_SCENE),
                Map.entry("set_border_lerp_size", CaptureAudience.DELIVERED_BY_SCENE),
                Map.entry("set_border_size", CaptureAudience.DELIVERED_BY_SCENE),
                Map.entry("set_border_warning_delay", CaptureAudience.DELIVERED_BY_SCENE),
                Map.entry("set_border_warning_distance", CaptureAudience.DELIVERED_BY_SCENE),
                Map.entry("set_default_spawn_position", CaptureAudience.DELIVERED_BY_SCENE),
                Map.entry("set_time", CaptureAudience.DELIVERED_BY_SCENE));
        for (Map.Entry<String, CaptureAudience> entry : expected.entrySet()) {
            PacketDelivery delivery = packetDelivery(entry.getKey());
            assertEquals(entry.getValue(), delivery.audience(new Object()), entry.getKey());
        }
        assertTrue(packetDelivery("game_event").fromSceneOnly());
        assertFalse(packetDelivery("sound").fromSceneOnly());
    }

    @Test
    void explosionCopiesDifferOnlyInKnockback() {
        PacketDelivery delivery = packetDelivery("explode");
        Vec3 center = new Vec3(10.5, 64, -3.5);

        Object alex = identity(delivery, explosion(center, Optional.of(new Vec3(0.4, 0.2, 0))));
        Object steve = identity(delivery, explosion(center, Optional.empty()));
        Object elsewhere = identity(delivery, explosion(new Vec3(30, 64, 0), Optional.empty()));

        assertEquals(alex, steve);
        assertNotEquals(alex, elsewhere);
        assertEquals(CaptureAudience.EAR_WORLD_INHERENT,
                delivery.audience(explosion(center, Optional.empty())));
    }

    @Test
    void levelEventAudienceAndIdentityFollowGlobalAndLocalEvents() {
        PacketDelivery delivery = packetDelivery("level_event");

        ClientboundLevelEventPacket global = new ClientboundLevelEventPacket(
                1023, new BlockPos(32, 70, 0), 0, true);
        ClientboundLevelEventPacket globalOther = new ClientboundLevelEventPacket(
                1023, new BlockPos(-8, 64, 31), 0, true);
        ClientboundLevelEventPacket local = new ClientboundLevelEventPacket(
                2001, new BlockPos(1, 64, 1), 5, false);
        ClientboundLevelEventPacket otherLocal = new ClientboundLevelEventPacket(
                2001, new BlockPos(2, 64, 1), 5, false);

        assertEquals(identity(delivery, global), identity(delivery, globalOther));
        assertNotEquals(identity(delivery, local), identity(delivery, otherLocal));
        assertEquals(CaptureAudience.EAR_WORLD_INHERENT, delivery.audience(global));
        assertEquals(CaptureAudience.SERVER_AUTHORITY, delivery.audience(local));
    }

    @Test
    void playerChatCopiesDifferOnlyInTheirRecipientIndex() {
        PacketDelivery delivery = packetDelivery("player_chat");
        UUID sender = UUID.randomUUID();
        Instant sent = Instant.ofEpochSecond(1_000);

        Object alex = identity(delivery, chat(0, sender, 4, "hello", sent));
        Object steve = identity(delivery, chat(17, sender, 4, "hello", sent));
        Object next = identity(delivery, chat(1, sender, 5, "hello", sent.plusSeconds(1)));

        assertEquals(alex, steve);
        assertNotEquals(alex, next);
        assertEquals(CaptureAudience.CHAT, delivery.audience(chat(0, sender, 4, "hello", sent)));
    }

    @Test
    void announcementTitlesHaveEqualPayloadIdentities() {
        for (String title : new String[] {
                "clear_titles", "set_action_bar_text", "set_subtitle_text",
                "set_title_text", "set_titles_animation"}) {
            PacketDelivery delivery = packetDelivery(title);
            assertEquals(CaptureAudience.ANNOUNCEMENT, delivery.audience(new Object()), title);
            assertEquals(delivery.identity("a", new byte[] {1, 2}),
                    delivery.identity("b", new byte[] {1, 2}), title);
            assertNotEquals(delivery.identity("a", new byte[] {1, 2}),
                    delivery.identity("a", new byte[] {1, 3}), title);
        }
    }

    private static PacketDelivery packetDelivery(String packet) {
        return Paper26_3ClientboundPacketCatalog.catalog()
                .require("play.clientbound.minecraft:" + packet)
                .packetDelivery();
    }

    private static Object identity(PacketDelivery delivery, Object packet) {
        return delivery.identity(packet, new byte[0]).orElseThrow();
    }

    private static ClientboundExplodePacket explosion(Vec3 center, Optional<Vec3> knockback) {
        return new ClientboundExplodePacket(
                center, 4.0F, 12, knockback, ParticleTypes.EXPLOSION,
                SoundEvents.GENERIC_EXPLODE, WeightedList.of(), true);
    }

    private static ClientboundPlayerChatPacket chat(
            int globalIndex, UUID sender, int index, String content, Instant sent) {
        ChatType type = new ChatType(
                ChatTypeDecoration.withSender("chat.type.text"),
                ChatTypeDecoration.withSender("chat.type.text.narrate"));
        return new ClientboundPlayerChatPacket(
                globalIndex, sender, index, Optional.empty(),
                new SignedMessageBody.Packed(content, sent, 7L, LastSeenMessages.Packed.EMPTY),
                Optional.empty(), FilterMask.PASS_THROUGH,
                new ChatType.Bound(Holder.direct(type), Component.literal("Alex"), Optional.empty()));
    }
}
