package dev.voldechse.replayframework.studio.ui.subject;

import java.util.List;
import org.bukkit.inventory.ItemStack;

/** Placing items into the slots of a menu. */
final class Slots {
    static final int ROW = 9;
    static final int MAX_ROWS = 6;

    private Slots() {
    }

    /** Puts as many items as fit from {@code start} on; returns the slot after the last one. */
    static int place(ItemStack[] slots, int start, List<ItemStack> items, int room) {
        int count = Math.max(0, Math.min(items.size(), room));
        for (int index = 0; index < count; index++) {
            slots[start + index] = items.get(index);
        }
        return start + count;
    }
}
