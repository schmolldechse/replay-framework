package dev.voldechse.replayframework.studio.ui.subject;

import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * A player, laid out like inventory viewers do: row 1 holds the helmet,
 * chestplate, leggings, boots and the off hand, then an info item. The
 * inventory fills rows 2 to 4, the hotbar row 5, and row 6 marks the selected
 * hotbar slot. The main hand is that slot, so it has none of its own.
 */
final class PlayerView implements SubjectView {
    private static final List<EquipmentSlot> EQUIPMENT = List.of(
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.OFF_HAND);
    private static final int INVENTORY = Slots.ROW;
    private static final int HOTBAR = 4 * Slots.ROW;
    private static final int MARKER = 5 * Slots.ROW;

    @Override
    public Shape shape(Optional<SubjectState> state) {
        return Shape.chest(Slots.MAX_ROWS);
    }

    @Override
    public ItemStack[] layout(
            Locale locale, Optional<RecordedEntity> entity, Optional<SubjectState> state, int size) {
        ItemStack[] slots = new ItemStack[size];
        Map<EquipmentSlot, ItemStack> worn = SubjectInfo.equipment(entity, state);
        for (int slot = 0; slot < EQUIPMENT.size(); slot++) {
            ItemStack item = worn.get(EQUIPMENT.get(slot));
            slots[slot] = item != null ? item : placeholder(locale, EQUIPMENT.get(slot));
        }
        slots[SubjectInfo.SLOT] = SubjectInfo.of(locale, entity, state);
        if (!SubjectViews.isPlayer(state)) {
            return slots;
        }
        Slots.place(slots, INVENTORY, state.get().aspect(SubjectState.INVENTORY).orElseThrow().items(), 3 * Slots.ROW);
        SubjectState.Section hotbar = state.get().aspect(SubjectState.HOTBAR).orElseThrow();
        Slots.place(slots, HOTBAR, hotbar.items(), Slots.ROW);
        hotbar.selected().ifPresent(selected -> slots[MARKER + selected] = marker(locale));
        return slots;
    }

    /** Stands in for a slot a player wears nothing in. The pack gives it a picture. */
    static ItemStack placeholder(Locale locale, EquipmentSlot slot) {
        String name = switch (slot) {
            case HEAD -> "helmet";
            case CHEST -> "chestplate";
            case LEGS -> "leggings";
            case FEET -> "boots";
            default -> "offhand";
        };
        String key = switch (slot) {
            case HEAD -> "replay-studio.subject-menu.empty-helmet.item";
            case CHEST -> "replay-studio.subject-menu.empty-chestplate.item";
            case LEGS -> "replay-studio.subject-menu.empty-leggings.item";
            case FEET -> "replay-studio.subject-menu.empty-boots.item";
            default -> "replay-studio.subject-menu.empty-offhand.item";
        };
        ItemStack item = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Texts.line(locale, key));
        meta.setItemModel(NamespacedKey.fromString("replay_studio:empty_" + name));
        item.setItemMeta(meta);
        return item;
    }

    private static ItemStack marker(Locale locale) {
        ItemStack item = new ItemStack(Material.LIME_STAINED_GLASS_PANE);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Texts.line(locale, "replay-studio.subject-menu.selected-slot.item"));
        item.setItemMeta(meta);
        return item;
    }
}
