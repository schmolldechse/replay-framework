package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect.sound;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.nms.sound.ListenerSound;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.PacketRewriteResult;
import dev.voldechse.replayframework.format.RawPacketFrame;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Objects;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Complete decode, preserve, and rebuild contract for {@code minecraft:sound}. */
final class SoundPacketDefinition extends ClientboundPacketDefinition<NmsReplayPacketRewriter> {

    static final String IDENTIFIER = "minecraft:sound";

    SoundPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.ephemeral(PacketDescriptor.PlaybackScope.SAFE));
    }

    @Override
    protected Object decode(RawPacketFrame frame, PacketCodec<Object> codec) {
        Object decoded = super.decode(frame, codec);
        if (!(decoded instanceof ClientboundSoundPacket packet)) {
            throw new IncompatibleAdapterException(
                    "decoded type for " + typeName() + " was "
                            + decoded.getClass().getName()
                            + ", expected " + ClientboundSoundPacket.class.getName());
        }

        WireFields wireFields = readWireFields(frame.payload().toByteArray());
        if (packet.getSource() != wireFields.source()
                || Float.floatToRawIntBits(packet.getVolume())
                        != Float.floatToRawIntBits(wireFields.volume())
                || Float.floatToRawIntBits(packet.getPitch())
                        != Float.floatToRawIntBits(wireFields.pitch())
                || packet.getSeed() != wireFields.seed()
                || (wireFields.inlineSound() != null
                        && !packet.getSound().value().equals(wireFields.inlineSound()))) {
            throw new IncompatibleAdapterException(
                    "sound native codec and raw payload fields disagree");
        }

        return new Value(
                packet.getSound().value(),
                packet.getSource(),
                wireFields.x(),
                wireFields.y(),
                wireFields.z(),
                packet.getVolume(),
                packet.getPitch(),
                packet.getSeed());
    }

    @Override
    protected PacketRewriteResult rewriteSafe(
            Object decodedPacket,
            NmsReplayPacketRewriter context) {
        if (!(decodedPacket instanceof Value value)) {
            throw new IncompatibleAdapterException(
                    "sound rewrite requires the original fixed-point coordinate values");
        }
        return PacketRewriteResult.send(ListenerSound.read(value.sound())
                .map(near -> rebuild(value, near.sound(), near.heardAt(value.place(), context.listener())))
                .orElseGet(() -> rebuild(value, value.sound(), value.place())));
    }

    private static ClientboundSoundPacket rebuild(Value value, SoundEvent sound, Vec3 place) {
        // The native getters divide raw Int coordinates by 8.0F, which loses low bits at large
        // positions. Convert the preserved Int values through double; division and multiplication
        // by eight are exact in binary floating point, so the native constructor restores them.
        return new ClientboundSoundPacket(
                Holder.direct(sound),
                value.source(),
                place.x,
                place.y,
                place.z,
                value.volume(),
                value.pitch(),
                value.seed());
    }

    private static WireFields readWireFields(byte[] payload) {
        ByteBuf bytes = Unpooled.wrappedBuffer(payload);
        try {
            RegistryFriendlyByteBuf input = new RegistryFriendlyByteBuf(bytes, RegistryAccess.EMPTY);
            int holderId = VarInt.read(input);
            SoundEvent inlineSound = null;
            if (holderId == 0) {
                inlineSound = SoundEvent.DIRECT_STREAM_CODEC.decode(input);
            } else if (holderId < 0) {
                throw new IncompatibleAdapterException("sound contains an invalid sound-event holder id");
            }

            SoundSource source = input.readEnum(SoundSource.class);
            int x = input.readInt();
            int y = input.readInt();
            int z = input.readInt();
            float volume = input.readFloat();
            float pitch = input.readFloat();
            long seed = input.readLong();
            if (input.isReadable()) {
                throw new IncompatibleAdapterException("sound contains trailing payload bytes");
            }
            return new WireFields(inlineSound, source, x, y, z, volume, pitch, seed);
        } catch (IncompatibleAdapterException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new IncompatibleAdapterException("sound payload is truncated or malformed", exception);
        } finally {
            bytes.release();
        }
    }

    private record WireFields(
            SoundEvent inlineSound,
            SoundSource source,
            int x,
            int y,
            int z,
            float volume,
            float pitch,
            long seed) {}

    private record Value(
            SoundEvent sound,
            SoundSource source,
            int x,
            int y,
            int z,
            float volume,
            float pitch,
            long seed) {

        private Value {
            Objects.requireNonNull(sound, "sound");
            Objects.requireNonNull(sound.location(), "sound.location");
            Objects.requireNonNull(sound.fixedRange(), "sound.fixedRange");
            Objects.requireNonNull(source, "source");
            requireFinite(volume, "volume");
            requireFinite(pitch, "pitch");
            sound.fixedRange().ifPresent(range -> requireFinite(range, "sound.fixedRange"));
        }

        private Vec3 place() {
            return new Vec3(x / 8.0D, y / 8.0D, z / 8.0D);
        }

        private static void requireFinite(float value, String field) {
            if (!Float.isFinite(value)) {
                throw new IncompatibleAdapterException(
                        "sound contains a non-finite " + field + " value");
            }
        }
    }

    /** The server hands it to a path the hook watches; the hook is the source. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.sentByServer();
    }
}
