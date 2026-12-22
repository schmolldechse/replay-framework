package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect.animation;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import java.util.Objects;
import net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.component.SwingAnimation;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:swing_animation}.
 *
 * <p>Paper 26.3 sends an entity's arm swing as its own packet, through the
 * chunk source to every tracker of the entity, Argus eyes included; the
 * swing actions left {@code animate}. The hand and the swing animation of
 * the held item are kept as recorded; only the entity ID is mapped into the
 * playback session.</p>
 */
final class SwingAnimationPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundSwingAnimationPacket,
        SwingAnimationPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:swing_animation";

    SwingAnimationPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.ephemeral(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES),
                ClientboundSwingAnimationPacket.class);
    }

    @Override
    protected Value read(ClientboundSwingAnimationPacket packet) {
        return new Value(packet.entityId(), packet.hand(), packet.animation());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(new Value(
                context.mapEntityId(value.entityId()), value.hand(), value.animation()));
    }

    @Override
    protected ClientboundSwingAnimationPacket rebuild(Value value) {
        return new ClientboundSwingAnimationPacket(
                value.entityId(), value.hand(), value.animation());
    }

    record Value(int entityId, InteractionHand hand, SwingAnimation animation) {

        Value {
            Objects.requireNonNull(hand, "hand");
            Objects.requireNonNull(animation, "animation");
        }
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
