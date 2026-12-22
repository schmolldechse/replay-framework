package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.player;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.SceneTrack;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ValueRewriteResult;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:player_info_remove}.
 *
 * <p>Every UUID is remapped into the replay session's identity space. This
 * allows profile cleanup to affect replay-owned entries without removing the
 * observer's profile or any other live player.</p>
 */
final class Id070PlayerInfoRemovePacketDefinition extends RebuildingPacketDefinition<
        Paper26_3ReplayPacketRewriter,
        ClientboundPlayerInfoRemovePacket,
        Id070PlayerInfoRemovePacketDefinition.Value> {

    static final int PACKET_ID = 0x46;
    static final String IDENTIFIER = "minecraft:player_info_remove";

    Id070PlayerInfoRemovePacketDefinition() {
        super(
                PACKET_ID,
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES).deltaOnly(),
                ClientboundPlayerInfoRemovePacket.class);
    }

    @Override
    protected Value read(ClientboundPlayerInfoRemovePacket packet) {
        return new Value(packet.profileIds());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            Paper26_3ReplayPacketRewriter context) {
        return ValueRewriteResult.send(new Value(
                value.profileIds().stream().map(context::mapUuid).toList()));
    }

    @Override
    protected ClientboundPlayerInfoRemovePacket rebuild(Value value) {
        return new ClientboundPlayerInfoRemovePacket(value.profileIds());
    }

    record Value(List<UUID> profileIds) {
        Value {
            profileIds = List.copyOf(Objects.requireNonNull(profileIds, "profileIds"));
        }
    }

    /** The tab list is not a place: stream and checkpoint keep it in the global track. */
    @Override
    public SceneTrack sceneTrack() {
        return SceneTrack.GLOBAL;
    }

    /** Argus reads the player list; what a player is sent is that player's view. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredByScene();
    }
}
