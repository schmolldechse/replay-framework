package dev.voldechse.replayframework.studio.ui.subject;

import org.bukkit.event.inventory.InventoryType;

/**
 * The kind of menu a view needs.
 *
 * @param type the menu type, or null for a chest
 * @param size the number of slots
 */
public record Shape(InventoryType type, int size) {

    /** A chest with the given number of rows, at least one and at most six. */
    public static Shape chest(int rows) {
        return new Shape(null, Math.clamp(rows, 1, Slots.MAX_ROWS) * Slots.ROW);
    }

    /** A chest with as many rows as the slots need. */
    static Shape chestFor(int slots) {
        return chest((slots + Slots.ROW - 1) / Slots.ROW);
    }
}
