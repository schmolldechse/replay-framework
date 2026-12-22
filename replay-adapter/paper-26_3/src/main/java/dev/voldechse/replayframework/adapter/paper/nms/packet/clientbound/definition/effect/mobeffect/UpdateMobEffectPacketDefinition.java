package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect.mobeffect;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.PacketRewriteResult;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Objects;
import net.minecraft.network.VarInt;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;

/**
 * Identity-safe codec boundary for {@code minecraft:update_mob_effect}.
 *
 * <p>The public packet constructor rebuilds flags from four booleans and gets its
 * amplifier from {@code MobEffectInstance}, whose constructor clamps the value.
 * Replacing only the leading entity-ID VarInt preserves the complete wire
 * payload, including raw amplifier values and reserved flag bits; the native
 * connection codec still validates both decoded packet instances.</p>
 */
final class UpdateMobEffectPacketDefinition
        extends ClientboundPacketDefinition<NmsReplayPacketRewriter> {

    static final String IDENTIFIER = "minecraft:update_mob_effect";

    UpdateMobEffectPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES));
    }

    @Override
    public java.util.Optional<PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(PacketCheckpointFamily.RUNNING_EFFECT);
    }

    @Override
    protected Object decode(RawPacketFrame frame, PacketCodec<Object> codec) {
        Object decoded = super.decode(frame, codec);
        if (!(decoded instanceof ClientboundUpdateMobEffectPacket packet)) {
            throw new IncompatibleAdapterException(
                    "decoded type for " + typeName() + " was " + decoded.getClass().getName());
        }

        byte[] payload = Objects.requireNonNull(frame.payload(), "frame payload").toByteArray();
        int payloadEntityId = readEntityId(payload);
        if (payloadEntityId != packet.getEntityId()) {
            throw new IncompatibleAdapterException(
                    "decoded entity ID differs from the update_mob_effect payload");
        }
        return new DecodedPayload(frame.packetId(), packet.getEntityId(), payload);
    }

    @Override
    protected PacketRewriteResult rewriteIdentities(
            Object decodedPacket,
            NmsReplayPacketRewriter context) {
        if (!(decodedPacket instanceof DecodedPayload decoded)) {
            throw new IncompatibleAdapterException(
                    "decoded value for " + typeName() + " is not an update_mob_effect payload");
        }

        int playbackEntityId = context.mapEntityId(decoded.entityId());
        return PacketRewriteResult.send(new RebuiltPayload(
                decoded.packetId(),
                replaceEntityId(decoded.payload(), decoded.entityId(), playbackEntityId)));
    }

    @Override
    protected PacketCodec.EncodedPacket encode(
            Object packet,
            PacketCodec<Object> codec) {
        if (!(packet instanceof RebuiltPayload rebuilt)) {
            return super.encode(packet, codec);
        }

        RawPacketFrame frame = RawPacketFrame.untimed(
                rebuilt.packetId(), PacketPayload.owning(rebuilt.payload()));
        Object decoded = codec.decode(frame);
        if (!(decoded instanceof ClientboundUpdateMobEffectPacket nativePacket)) {
            throw new IncompatibleAdapterException(
                    "rewritten payload for " + typeName()
                            + " decoded as " + decoded.getClass().getName());
        }
        return super.encode(nativePacket, codec);
    }

    private static int readEntityId(byte[] payload) {
        ByteBuf input = Unpooled.wrappedBuffer(payload);
        try {
            return VarInt.read(input);
        } finally {
            input.release();
        }
    }

    private static byte[] replaceEntityId(byte[] payload, int expectedId, int replacementId) {
        ByteBuf input = Unpooled.wrappedBuffer(payload);
        ByteBuf output = Unpooled.buffer();
        try {
            int payloadEntityId = VarInt.read(input);
            if (payloadEntityId != expectedId) {
                throw new IncompatibleAdapterException(
                        "update_mob_effect entity ID changed between decode and rewrite");
            }

            VarInt.write(output, replacementId);
            output.writeBytes(input, input.readerIndex(), input.readableBytes());
            byte[] rewritten = new byte[output.readableBytes()];
            output.readBytes(rewritten);
            return rewritten;
        } finally {
            output.release();
            input.release();
        }
    }

    private record DecodedPayload(int packetId, int entityId, byte[] payload) {

        private DecodedPayload {
            payload = Objects.requireNonNull(payload, "payload").clone();
        }

        @Override
        public byte[] payload() {
            return payload.clone();
        }
    }

    private record RebuiltPayload(int packetId, byte[] payload) {

        private RebuiltPayload {
            payload = Objects.requireNonNull(payload, "payload").clone();
        }

        @Override
        public byte[] payload() {
            return payload.clone();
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
