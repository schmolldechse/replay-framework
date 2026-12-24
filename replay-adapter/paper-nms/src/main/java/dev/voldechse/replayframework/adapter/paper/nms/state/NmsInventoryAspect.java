package dev.voldechse.replayframework.adapter.paper.nms.state;

import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.state.Signature;
import dev.voldechse.replayframework.adapter.paper.state.StateAspect;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;

/**
 * A player's inventory window, its selected slot and with them its hotbar,
 * main inventory and equipment.
 *
 * <p>The server does not tell a player about every change of its own
 * inventory: in creative mode the client sets its slots itself, and while a
 * container is open the inventory is updated through that container's
 * window. So the inventory is looked at every tick, and reading it records
 * every change. The slots that differ are sent as single slots, or as the
 * whole window when too many differ.</p>
 */
final class NmsInventoryAspect implements StateAspect<Entity, NmsInventoryAspect.Reading> {

    /** Above this many changed slots, one packet with all slots is smaller than one per slot. */
    static final int MAX_SLOT_CHANGES = 12;

    private static final EquipmentSlot[] ARMOR_BY_MENU_SLOT = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    /** The inventory window and the selected slot at one moment. */
    record Reading(int stateId, List<ItemStack> items, int selected) {
    }

    @Override
    public RecordedSubject.Kind kind() {
        return RecordedSubject.Kind.PLAYER;
    }

    @Override
    public boolean appliesTo(Entity subject) {
        return subject instanceof ServerPlayer;
    }

    @Override
    public Optional<SubjectSample.Cadence> cadence() {
        return Optional.of(SubjectSample.Cadence.EVERY_TICK);
    }

    @Override
    public long signature(Entity subject) {
        ServerPlayer player = (ServerPlayer) subject;
        return Signature.with(
                NmsItems.signature(player.inventoryMenu.getItems()), player.getInventory().getSelectedSlot());
    }

    @Override
    public Reading read(Entity subject) {
        ServerPlayer player = (ServerPlayer) subject;
        var menu = player.inventoryMenu;
        return new Reading(
                menu.getStateId(), NmsItems.copies(menu.getItems()), player.getInventory().getSelectedSlot());
    }

    @Override
    public List<Object> packets(Reading reading) {
        return List.of(
                new ClientboundContainerSetContentPacket(
                        0, reading.stateId(), NmsItems.copies(reading.items()), ItemStack.EMPTY),
                new ClientboundSetHeldSlotPacket(reading.selected()));
    }

    @Override
    public List<Object> changes(Reading before, Reading now) {
        if (before.items().size() != now.items().size()) {
            return packets(now);
        }
        List<Object> changes = new ArrayList<>();
        for (int slot = 0; slot < now.items().size(); slot++) {
            if (!ItemStack.matches(now.items().get(slot), before.items().get(slot))) {
                changes.add(new ClientboundContainerSetSlotPacket(0, now.stateId(), slot, now.items().get(slot).copy()));
            }
        }
        if (changes.size() > MAX_SLOT_CHANGES) {
            changes.clear();
            changes.add(new ClientboundContainerSetContentPacket(
                    0, now.stateId(), NmsItems.copies(now.items()), ItemStack.EMPTY));
        }
        if (now.selected() != before.selected()) {
            changes.add(new ClientboundSetHeldSlotPacket(now.selected()));
        }
        return changes;
    }

    @Override
    public Decoding decoding() {
        return new Decoded();
    }

    private static final class Decoded implements Decoding {
        private final ItemStack[] hotbar = NmsItems.empty(Inventory.SELECTION_SIZE);
        private final ItemStack[] main = NmsItems.empty(Inventory.INVENTORY_SIZE - Inventory.SELECTION_SIZE);
        private final Map<EquipmentSlot, ItemStack> equipment = new EnumMap<>(EquipmentSlot.class);
        private int selected;

        @Override
        public boolean accept(Object packet) {
            switch (packet) {
                case ClientboundContainerSetContentPacket content when content.containerId() == 0 -> {
                    List<ItemStack> items = content.items();
                    for (int slot = 0; slot < items.size(); slot++) {
                        menuSlot(slot, items.get(slot));
                    }
                }
                case ClientboundContainerSetSlotPacket slot when slot.getContainerId() == 0 ->
                        menuSlot(slot.getSlot(), slot.getItem());
                case ClientboundSetPlayerInventoryPacket slot -> inventorySlot(slot.slot(), slot.contents());
                case ClientboundSetHeldSlotPacket held -> selected = held.slot();
                default -> {
                    return false;
                }
            }
            return true;
        }

        @Override
        public void finish(SubjectState.Builder state) {
            boolean inHotbar = selected >= 0 && selected < hotbar.length;
            if (inHotbar) {
                equipment.put(EquipmentSlot.MAINHAND, hotbar[selected]);
            }
            state.put(SubjectState.EQUIPMENT, new SubjectState.Equipment(NmsItems.bukkit(equipment)));
            state.put(SubjectState.HOTBAR, new SubjectState.Section(
                    SubjectState.HOTBAR.id(), NmsItems.bukkit(hotbar),
                    inHotbar ? OptionalInt.of(selected) : OptionalInt.empty()));
            state.put(SubjectState.INVENTORY, new SubjectState.Section(
                    SubjectState.INVENTORY.id(), NmsItems.bukkit(main), OptionalInt.empty()));
        }

        /** A slot of the inventory window: crafting, armor, main, hotbar, off hand. */
        private void menuSlot(int slot, ItemStack item) {
            if (slot >= InventoryMenu.ARMOR_SLOT_START && slot < InventoryMenu.ARMOR_SLOT_END) {
                equipment.put(ARMOR_BY_MENU_SLOT[slot - InventoryMenu.ARMOR_SLOT_START], item.copy());
            } else if (slot >= InventoryMenu.INV_SLOT_START && slot < InventoryMenu.INV_SLOT_END) {
                main[slot - InventoryMenu.INV_SLOT_START] = item.copy();
            } else if (slot >= InventoryMenu.USE_ROW_SLOT_START && slot < InventoryMenu.USE_ROW_SLOT_END) {
                hotbar[slot - InventoryMenu.USE_ROW_SLOT_START] = item.copy();
            } else if (slot == InventoryMenu.SHIELD_SLOT) {
                equipment.put(EquipmentSlot.OFFHAND, item.copy());
            }
        }

        /** A slot in the numbering of the player's inventory: hotbar, main, then equipment. */
        private void inventorySlot(int slot, ItemStack item) {
            if (slot >= 0 && slot < Inventory.SELECTION_SIZE) {
                hotbar[slot] = item.copy();
            } else if (slot >= Inventory.SELECTION_SIZE && slot < Inventory.INVENTORY_SIZE) {
                main[slot - Inventory.SELECTION_SIZE] = item.copy();
            } else {
                EquipmentSlot equipped = Inventory.EQUIPMENT_SLOT_MAPPING.get(slot);
                if (equipped != null) {
                    equipment.put(equipped, item.copy());
                }
            }
        }
    }
}
