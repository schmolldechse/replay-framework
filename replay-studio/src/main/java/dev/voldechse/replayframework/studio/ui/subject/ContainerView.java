package dev.voldechse.replayframework.studio.ui.subject;

import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.key.Key;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;

/**
 * A container block as the real block shows it: a furnace as a furnace, a
 * hopper as a hopper, anything else as a chest of as many rows as it has
 * slots. It holds its content and nothing else.
 */
final class ContainerView implements SubjectView {
    /** Block types that open as the menu of the same type, if the recorded slots fit it. */
    private static final Map<String, InventoryType> MENUS = Map.ofEntries(
            Map.entry("furnace", InventoryType.FURNACE),
            Map.entry("blast_furnace", InventoryType.BLAST_FURNACE),
            Map.entry("smoker", InventoryType.SMOKER),
            Map.entry("hopper", InventoryType.HOPPER),
            Map.entry("dispenser", InventoryType.DISPENSER),
            Map.entry("dropper", InventoryType.DROPPER),
            Map.entry("brewing_stand", InventoryType.BREWING));
    /** What a container without recorded content shows. */
    private static final int EMPTY_SLOTS = 27;

    private final Key block;

    ContainerView(Key block) {
        this.block = block;
    }

    @Override
    public Shape shape(Optional<SubjectState> state) {
        int slots = slots(state);
        InventoryType type = block.value().endsWith("shulker_box") ? InventoryType.SHULKER_BOX : MENUS.get(block.value());
        if (type != null && slots == type.getDefaultSize()) {
            return new Shape(type, slots);
        }
        return Shape.chestFor(slots == 0 ? EMPTY_SLOTS : slots);
    }

    @Override
    public ItemStack[] layout(
            Locale locale, Optional<RecordedEntity> entity, Optional<SubjectState> state, int size) {
        ItemStack[] slots = new ItemStack[size];
        int next = 0;
        for (SubjectState.Section section : state.map(SubjectState::sections).orElse(List.of())) {
            next = Slots.place(slots, next, section.items(), size - next);
        }
        return slots;
    }

    static int slots(Optional<SubjectState> state) {
        return state.map(known -> known.sections().stream().mapToInt(section -> section.items().size()).sum())
                .orElse(0);
    }
}
