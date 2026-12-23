package dev.voldechse.replayframework.adapter.paper.nms.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.authlib.GameProfile;
import dev.voldechse.replayframework.adapter.content.ObserverAnchor;
import dev.voldechse.replayframework.adapter.content.RecordedScene;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.numbers.RecordedPackets;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.PlayPackets;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import dev.voldechse.replayframework.adapter.paper.nms.state.NmsEffects;
import dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.viewer.PlaybackEmissionMode;
import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.RecordedPlayer;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.kyori.adventure.key.Key;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** What an adapter says about recorded frames, with real packets and no player connection. */
class NmsRecordedContentTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final int ALEX_ENTITY = 1150;

    private static RecordedPackets recorded;
    private static NmsRecordedContent content;

    @BeforeAll
    static void bootstrap() {
        recorded = new RecordedPackets();
        NmsAdapterVersion version = new NmsAdapterVersion();
        PacketRegistry registry = NmsPacketRegistry.discover(version);
        content = new NmsRecordedContent(
                registry, recorded.decoder()::decode, recorded.registries(), version.minecraft());
    }

    @Test
    void aSceneNamesItsPlayersFromTheGlobalTrack() {
        RecordedScene scene = content.scene(
                OVERWORLD,
                List.of(name(ALEX, "Alex")),
                List.of(spawn(ALEX_ENTITY, ALEX, EntityTypes.PLAYER, 10), spawn(3, new UUID(0L, 3L), EntityTypes.COW, 5)));

        assertEquals(List.of("Alex"), scene.players().stream().map(RecordedPlayer::name).toList());
        assertEquals(Key.key(OVERWORLD), scene.players().getFirst().location().orElseThrow().world());
        assertEquals(Set.of(Key.key("minecraft:player"), Key.key("minecraft:cow")),
                scene.entities().stream().map(RecordedEntity::type).collect(Collectors.toSet()));
    }

    /**
     * A player keeps its entity ID when it changes the world. The world it left
     * reports the removal of that ID, which must not touch the world it is in.
     */
    @Test
    void aPlayerIsInTheWorldItWentToAlthoughTheOldWorldRemovedItsEntity() {
        List<RawPacketFrame> global = List.of(name(ALEX, "Alex"));
        List<RawPacketFrame> left = List.of(
                spawn(ALEX_ENTITY, ALEX, EntityTypes.PLAYER, 39),
                recorded.frame(new ClientboundRemoveEntitiesPacket(ALEX_ENTITY)));
        List<RawPacketFrame> entered = List.of(spawn(ALEX_ENTITY, ALEX, EntityTypes.PLAYER, 242));

        assertEquals(Optional.empty(), content.scene(NETHER, global, left).players().getFirst().location());
        RecordedPlayer.Location there =
                content.scene(OVERWORLD, global, entered).players().getFirst().location().orElseThrow();
        assertEquals(Key.key(OVERWORLD), there.world());
        assertEquals(242, there.x(), 1.0e-9);
    }

    /** What an entity has when it appears follows its spawn, and each change is a packet of its own. */
    @Test
    void anEntityHasTheEffectsItWasLastSaidToHave() {
        MobEffectInstance speed = new MobEffectInstance(MobEffects.SPEED, 200, 1);
        MobEffectInstance luck = new MobEffectInstance(MobEffects.LUCK, 100, 0);
        List<RawPacketFrame> frames = new ArrayList<>(List.of(spawn(3, new UUID(0L, 3L), EntityTypes.COW, 5)));
        frames.addAll(said(NmsEffects.active(3, List.of(speed, luck))));
        assertEquals(Set.of(PotionEffectType.SPEED, PotionEffectType.LUCK), effects(frames));

        frames.addAll(said(NmsEffects.ended(3, List.of(luck))));
        assertEquals(Set.of(PotionEffectType.SPEED), effects(frames));

        frames.add(spawn(3, new UUID(0L, 3L), EntityTypes.COW, 5));
        assertEquals(Set.of(), effects(frames));
    }

    private static Set<PotionEffectType> effects(List<RawPacketFrame> frames) {
        return content.scene(OVERWORLD, List.of(), frames).entities().getFirst().effects().stream()
                .map(PotionEffect::getType)
                .collect(Collectors.toSet());
    }

    private static List<RawPacketFrame> said(List<Object> packets) {
        return packets.stream().map(packet -> recorded.frame((Packet<?>) packet)).toList();
    }

    @Test
    void readsTheStateOfAPlayer() {
        SubjectState state = content.subject(RecordedSubject.player(ALEX), List.of(
                recorded.frame(new ClientboundSetHealthPacket(20, 20, 5)),
                recorded.frame(new ClientboundSetHealthPacket(7.5F, 18, 0)))).orElseThrow();

        assertEquals(new SubjectState.Vitals(7.5, 18, 0), state.aspect(SubjectState.VITALS).orElseThrow());
    }

    @Test
    void placesAViewerAtPlayersFirstAndNeverAtThings() {
        List<ObserverAnchor> anchors = content.observerAnchors(OVERWORLD, List.of(
                spawn(1, new UUID(0L, 1L), EntityTypes.COW, 1),
                spawn(2, new UUID(0L, 2L), EntityTypes.PLAYER, 2),
                spawn(3, new UUID(0L, 3L), EntityTypes.ARMOR_STAND, 3)));

        assertEquals(List.of(ObserverAnchor.Kind.PLAYER, ObserverAnchor.Kind.ENTITY),
                anchors.stream().map(ObserverAnchor::kind).toList());
        assertEquals(List.of(2.0, 1.0), anchors.stream().map(ObserverAnchor::x).toList());
        assertEquals(OVERWORLD, anchors.getFirst().world());
    }

    /**
     * A seek drops frames that do not last, such as sounds. If one of these
     * packets were among them, a viewer would be shown another scene after a
     * seek than the recording says there is.
     */
    @Test
    void aSeekReplaysEveryPacketASceneIsReadFrom() {
        PacketRegistry registry = NmsPacketRegistry.discover(new NmsAdapterVersion());
        for (String type : List.of("player_info_update", "player_info_remove", "add_entity", "remove_entities",
                "move_entity_pos", "move_entity_pos_rot", "move_entity_rot", "entity_position_sync",
                "teleport_entity", "set_entity_data", "set_equipment", "update_mob_effect", "remove_mob_effect",
                "update_attributes")) {
            RawPacketFrame frame = RawPacketFrame.untimed(
                    PlayPackets.id("minecraft:" + type), PacketPayload.copyOf(new byte[0]));
            assertTrue(PaperPlaybackBridge.shouldReplay(frame, PlaybackEmissionMode.RECONSTRUCTION, registry), type);
        }
    }

    private static RawPacketFrame spawn(int id, UUID uuid, EntityType<?> type, double x) {
        return recorded.frame(new ClientboundAddEntityPacket(id, uuid, x, 64, 0, 0, 0, type, 0, Vec3.ZERO, 0));
    }

    private static RawPacketFrame name(UUID id, String name) {
        return recorded.frame(new ClientboundPlayerInfoUpdatePacket(
                EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER),
                new ClientboundPlayerInfoUpdatePacket.Entry(
                        id, new GameProfile(id, name), true, 0, GameType.SURVIVAL, null, true, 0, null)));
    }
}
