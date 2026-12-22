package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.state;

import com.mojang.datafixers.util.Pair;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.nms.state.NmsReplayItems;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import java.util.List;
import java.util.Objects;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:set_equipment}.
 *
 * <p>The native codec owns the continuation-bit and optional item-stack framing.
 * This definition preserves the ordered entries while changing only the entity
 * identity and detaching mutable item stacks from both native packets.
 */
final class SetEquipmentPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundSetEquipmentPacket,
        SetEquipmentPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:set_equipment";

    SetEquipmentPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES),
                ClientboundSetEquipmentPacket.class);
    }

    @Override
    public java.util.Optional<PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(PacketCheckpointFamily.EQUIPMENT);
    }

    @Override
    protected Value read(ClientboundSetEquipmentPacket packet) {
        return new Value(
                packet.getEntity(),
                packet.getSlots().stream()
                        .map(entry -> new EquipmentEntry(entry.getFirst(), entry.getSecond()))
                        .toList());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(new Value(
                context.mapEntityId(value.entityId()),
                value.entries().stream()
                        .map(entry -> new EquipmentEntry(entry.slot(), NmsReplayItems.replay(entry.itemStack())))
                        .toList()));
    }

    @Override
    protected ClientboundSetEquipmentPacket rebuild(Value value) {
        return new ClientboundSetEquipmentPacket(
                value.entityId(),
                value.entries().stream()
                        .map(EquipmentEntry::toPacketEntry)
                        .toList());
    }

    /** Keeps the wire order; repeated slots must not be collapsed into a map. */
    record Value(int entityId, List<EquipmentEntry> entries) {

        Value {
            entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        }
    }

    /** Holds a detached stack and returns copies so mutable NMS state never escapes. */
    static final class EquipmentEntry {

        private final EquipmentSlot slot;
        private final ItemStack itemStack;

        EquipmentEntry(EquipmentSlot slot, ItemStack itemStack) {
            this.slot = Objects.requireNonNull(slot, "slot");
            this.itemStack = Objects.requireNonNull(itemStack, "itemStack").copy();
        }

        EquipmentSlot slot() {
            return slot;
        }

        ItemStack itemStack() {
            return itemStack.copy();
        }

        Pair<EquipmentSlot, ItemStack> toPacketEntry() {
            return Pair.of(slot, itemStack.copy());
        }
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
