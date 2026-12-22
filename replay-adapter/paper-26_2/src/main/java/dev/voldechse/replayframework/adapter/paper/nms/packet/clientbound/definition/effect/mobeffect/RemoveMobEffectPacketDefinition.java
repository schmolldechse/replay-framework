package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect.mobeffect;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import java.util.Objects;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.world.effect.MobEffect;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:remove_mob_effect}.
 *
 * <p>The entity ID targets the replay entity whose status effect is removed.
 * The effect itself is a registry-bound holder, so retain it for the native
 * registry-aware codec instead of replacing it with a version-specific ID.</p>
 */
final class RemoveMobEffectPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundRemoveMobEffectPacket,
        RemoveMobEffectPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:remove_mob_effect";

    RemoveMobEffectPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES).deltaOnly(),
                ClientboundRemoveMobEffectPacket.class);
    }

    @Override
    protected Value read(ClientboundRemoveMobEffectPacket packet) {
        return new Value(packet.entityId(), packet.effect());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(
                new Value(context.mapEntityId(value.entityId()), value.effect()));
    }

    @Override
    protected ClientboundRemoveMobEffectPacket rebuild(Value value) {
        return new ClientboundRemoveMobEffectPacket(value.entityId(), value.effect());
    }

    record Value(int entityId, Holder<MobEffect> effect) {

        Value {
            Objects.requireNonNull(effect, "effect");
        }
    }

    /** A player's own effects are sampled; an eye gets the others' when it is paired with them. */
    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }

    private record EffectKey(int entityId, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect) {
    }
}
