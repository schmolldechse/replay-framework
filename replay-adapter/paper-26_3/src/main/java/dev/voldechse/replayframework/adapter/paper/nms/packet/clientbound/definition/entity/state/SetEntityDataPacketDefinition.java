package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.state;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.nms.state.NmsReplayItems;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.VibrationParticleOption;
import net.minecraft.network.VarInt;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gameevent.EntityPositionSource;

/** Complete read/rewrite/rebuild contract for {@code minecraft:set_entity_data}. */
final class SetEntityDataPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundSetEntityDataPacket,
        SetEntityDataPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:set_entity_data";

    SetEntityDataPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES),
                ClientboundSetEntityDataPacket.class);
    }

    @Override
    public java.util.Optional<PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(PacketCheckpointFamily.ENTITY_METADATA);
    }

    @Override
    protected Value read(ClientboundSetEntityDataPacket packet) {
        return new Value(packet.id(), packet.packedItems());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        EntityType<?> entityType = context.recordedEntityType(value.entityId()).orElse(null);
        List<SynchedEntityData.DataValue<?>> packedItems =
                new ArrayList<>(value.packedItems().size());
        for (SynchedEntityData.DataValue<?> item : value.packedItems()) {
            packedItems.add(rewriteDataValue(item, entityType, context));
        }
        return ValueRewriteResult.send(new Value(
                context.mapEntityId(value.entityId()), packedItems));
    }

    @Override
    protected ClientboundSetEntityDataPacket rebuild(Value value) {
        return new ClientboundSetEntityDataPacket(value.entityId(), value.packedItems());
    }

    private static SynchedEntityData.DataValue<?> rewriteDataValue(
            SynchedEntityData.DataValue<?> item,
            EntityType<?> entityType,
            NmsReplayPacketRewriter context) {
        if (item.serializer() == EntityDataSerializers.ITEM_STACK) {
            // Item frames, dropped items and item displays show their item.
            ItemStack shown = (ItemStack) item.value();
            ItemStack replayed = NmsReplayItems.replay(shown);
            return replayed == shown ? item : withValue(item, replayed);
        }

        if (item.serializer() == EntityDataSerializers.OPTIONAL_LIVING_ENTITY_REFERENCE) {
            @SuppressWarnings("unchecked")
            Optional<EntityReference<LivingEntity>> references =
                    (Optional<EntityReference<LivingEntity>>) item.value();
            if (references.isEmpty()) {
                return item;
            }
            return withValue(item, references.map(reference ->
                    EntityReference.<LivingEntity>of(context.mapUuid(reference.getUUID()))));
        }

        if (item.serializer() == EntityDataSerializers.OPTIONAL_UNSIGNED_INT) {
            OptionalInt reference = (OptionalInt) item.value();
            if (reference.isEmpty()) {
                return item;
            }
            // Paper also uses this serializer for Player shoulder-parrot variants, so the
            // serializer alone cannot tell a variant ID from a live entity ID.
            if (entityType == null) {
                throw new IncompatibleAdapterException(
                        "cannot isolate entity-data OptionalInt without the target entity type");
            }
            if (entityType == EntityTypes.FIREWORK_ROCKET || entityType == EntityTypes.FROG) {
                return withValue(item, OptionalInt.of(context.mapEntityId(reference.getAsInt())));
            }
            if (entityType == EntityTypes.PLAYER) {
                // Player metadata uses this same serializer for parrot variant IDs.
                return item;
            }
            throw new IncompatibleAdapterException(
                    "cannot safely interpret entity-data OptionalInt for " + entityType);
        }

        if (item.serializer() == EntityDataSerializers.PARTICLE) {
            return withValue(item, rewriteParticle((ParticleOptions) item.value(), context));
        }

        if (item.serializer() == EntityDataSerializers.PARTICLES) {
            @SuppressWarnings("unchecked")
            List<ParticleOptions> particles = (List<ParticleOptions>) item.value();
            return withValue(item, particles.stream()
                    .map(particle -> rewriteParticle(particle, context))
                    .toList());
        }

        return item;
    }

    private static ParticleOptions rewriteParticle(
            ParticleOptions particle,
            NmsReplayPacketRewriter context) {
        if (!(particle instanceof VibrationParticleOption vibration)
                || !(vibration.getDestination() instanceof EntityPositionSource entitySource)) {
            return particle;
        }
        return new VibrationParticleOption(
                rewriteEntityPositionSource(entitySource, context),
                vibration.getArrivalInTicks());
    }

    private static EntityPositionSource rewriteEntityPositionSource(
            EntityPositionSource source,
            NmsReplayPacketRewriter context) {
        ByteBuf encoded = Unpooled.buffer();
        try {
            EntityPositionSource.STREAM_CODEC.encode(encoded, source);
            int recordedEntityId = VarInt.read(encoded);
            float yOffset = encoded.readFloat();

            ByteBuf rewritten = Unpooled.buffer();
            try {
                VarInt.write(rewritten, context.mapEntityId(recordedEntityId));
                rewritten.writeFloat(yOffset);
                return EntityPositionSource.STREAM_CODEC.decode(rewritten);
            } finally {
                rewritten.release();
            }
        } finally {
            encoded.release();
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static SynchedEntityData.DataValue<?> withValue(
            SynchedEntityData.DataValue<?> original,
            Object rewrittenValue) {
        return new SynchedEntityData.DataValue(
                original.id(), original.serializer(), rewrittenValue);
    }

    record Value(int entityId, List<SynchedEntityData.DataValue<?>> packedItems) {

        Value {
            Objects.requireNonNull(packedItems, "packedItems");
            packedItems = List.copyOf(packedItems);
            for (SynchedEntityData.DataValue<?> item : packedItems) {
                if (item.id() < 0 || item.id() >= ClientboundSetEntityDataPacket.EOF_MARKER) {
                    throw new IncompatibleAdapterException(
                            "set_entity_data metadata IDs must be in the unsigned-byte range 0-254");
                }
            }
        }
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
