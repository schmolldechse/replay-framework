package dev.voldechse.replayframework.adapter.paper.nms.numbers;

import com.mojang.datafixers.util.Pair;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.clock.ClockNetworkState;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.entity.BannerPatternLayers;

/**
 * Takes out of a decoded packet what refers to entries this server lacks: the
 * enchantment of an item, the layer of a banner, a clock. The rest of the
 * packet stays.
 */
final class MissingEntryFilter {

    /** The most slots a container item can have. */
    private static final int CONTAINER_SLOTS = 256;

    private final RegistryAccess server;

    MissingEntryFilter(RegistryAccess server) {
        this.server = server;
    }

    /** The packet with entries of this server only, empty when nothing of it is left. */
    Optional<Packet<?>> apply(Packet<?> packet) {
        return Optional.ofNullable(switch (packet) {
            case ClientboundSetEquipmentPacket equipment -> new ClientboundSetEquipmentPacket(
                    equipment.getEntity(), equipment(equipment.getSlots()));
            case ClientboundContainerSetContentPacket content -> new ClientboundContainerSetContentPacket(
                    content.containerId(), content.stateId(),
                    content.items().stream().map(this::item).toList(), item(content.carriedItem()));
            case ClientboundContainerSetSlotPacket slot -> new ClientboundContainerSetSlotPacket(
                    slot.getContainerId(), slot.getStateId(), slot.getSlot(), item(slot.getItem()));
            case ClientboundSetPlayerInventoryPacket slot ->
                    new ClientboundSetPlayerInventoryPacket(slot.slot(), item(slot.contents()));
            case ClientboundSetEntityDataPacket data ->
                    new ClientboundSetEntityDataPacket(data.id(), values(data.packedItems()));
            case ClientboundSetTimePacket time -> new ClientboundSetTimePacket(time.gameTime(), clocks(time.clockUpdates()));
            default -> null;
        });
    }

    private List<Pair<EquipmentSlot, ItemStack>> equipment(List<Pair<EquipmentSlot, ItemStack>> slots) {
        return slots.stream().map(slot -> Pair.of(slot.getFirst(), item(slot.getSecond()))).toList();
    }

    private static Map<Holder<WorldClock>, ClockNetworkState> clocks(Map<Holder<WorldClock>, ClockNetworkState> clocks) {
        Map<Holder<WorldClock>, ClockNetworkState> known = new HashMap<>(clocks);
        known.keySet().removeIf(clock -> !clock.isBound());
        return known;
    }

    private List<SynchedEntityData.DataValue<?>> values(List<SynchedEntityData.DataValue<?>> values) {
        List<SynchedEntityData.DataValue<?>> known = new ArrayList<>(values.size());
        for (SynchedEntityData.DataValue<?> value : values) {
            if (value.value() instanceof ItemStack item) {
                known.add(withItem(value, item(item)));
            } else if (writable(value.serializer().codec(), value.value())) {
                known.add(value);
            }
        }
        return known;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static SynchedEntityData.DataValue<?> withItem(SynchedEntityData.DataValue<?> value, ItemStack item) {
        return new SynchedEntityData.DataValue(value.id(), value.serializer(), item);
    }

    private ItemStack item(ItemStack item) {
        return item.isEmpty()
                ? item
                : new ItemStack(item.typeHolder(), item.getCount(), components(item.getComponentsPatch()));
    }

    private ItemStackTemplate item(ItemStackTemplate item) {
        return new ItemStackTemplate(item.item(), item.count(), components(item.components()));
    }

    private DataComponentPatch components(DataComponentPatch components) {
        DataComponentPatch.SplitResult split = components.split();
        DataComponentPatch.Builder known = DataComponentPatch.builder();
        split.removed().forEach(known::remove);
        for (TypedDataComponent<?> component : split.added()) {
            Object value = value(component.value());
            if (writable(component.type().streamCodec(), value)) {
                set(known, component, value);
            }
        }
        return known.build();
    }

    @SuppressWarnings("unchecked")
    private static <T> void set(DataComponentPatch.Builder components, TypedDataComponent<T> component, Object value) {
        components.set(component.type(), (T) value);
    }

    /** What a component keeps when some of its parts are missing. Other components are kept or dropped whole. */
    private Object value(Object value) {
        return switch (value) {
            case ItemEnchantments enchantments -> {
                ItemEnchantments.Mutable known = new ItemEnchantments.Mutable(enchantments);
                known.removeIf(enchantment -> !enchantment.isBound());
                yield known.toImmutable();
            }
            case BannerPatternLayers banner -> new BannerPatternLayers(
                    banner.layers().stream().filter(layer -> layer.pattern().isBound()).toList());
            case BundleContents bundle -> new BundleContents(bundle.items().stream().map(this::item).toList());
            case ChargedProjectiles projectiles ->
                    new ChargedProjectiles(projectiles.items().stream().map(this::item).toList());
            case ItemContainerContents container -> {
                NonNullList<ItemStack> slots = NonNullList.withSize(CONTAINER_SLOTS, ItemStack.EMPTY);
                container.copyInto(slots);
                yield ItemContainerContents.fromItems(slots.stream().map(this::item).toList());
            }
            default -> value;
        };
    }

    /** Whether this server can send a value, which it cannot when the value refers to a missing entry. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private boolean writable(StreamCodec codec, Object value) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            codec.encode(new RegistryFriendlyByteBuf(buffer, server), value);
            return true;
        } catch (RuntimeException missing) {
            return false;
        } finally {
            buffer.release();
        }
    }
}
