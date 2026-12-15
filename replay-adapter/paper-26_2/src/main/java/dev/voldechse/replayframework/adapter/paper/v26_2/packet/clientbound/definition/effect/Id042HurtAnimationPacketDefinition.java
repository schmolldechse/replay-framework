package dev.voldechse.replayframework.adapter.paper.v26_2.packet.clientbound.definition.effect;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.v26_2.playback.Paper26_2ReplayPacketRewriter;

/**
 * Viewer-local hurt feedback for the player who was hit.
 *
 * <p>Paper's {@code ServerPlayer.indicateDamage} sends this packet only through
 * the damaged player's own connection; {@code LivingEntity.indicateDamage} is
 * empty, so no other entity broadcasts it. The entity ID names the victim for
 * that client's animation lookup and the yaw gives its personal damage
 * direction; neither makes this a scene packet.</p>
 *
 * <p>The observer-visible hurt animation is a different packet:
 * {@link Id025DamageEventPacketDefinition damage_event}, which
 * {@code ServerLevel.broadcastDamageEvent} sends to tracking players and whose
 * client handler sets the hurt time and sound. {@code hurt_animation} is
 * therefore {@link PacketDescriptor.PlaybackScope#VIEWER_LOCAL} and is
 * discarded; it must not be reclassified as a scene broadcast.</p>
 */
final class Id042HurtAnimationPacketDefinition
        extends ClientboundPacketDefinition<Paper26_2ReplayPacketRewriter> {

    static final int PACKET_ID = 0x2A;
    static final String IDENTIFIER = "minecraft:hurt_animation";

    Id042HurtAnimationPacketDefinition() {
        super(
                PACKET_ID,
                IDENTIFIER,
                PacketClassification.ephemeral(
                        PacketDescriptor.PlaybackScope.VIEWER_LOCAL));
    }
}
