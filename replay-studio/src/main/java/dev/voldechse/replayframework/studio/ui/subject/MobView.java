package dev.voldechse.replayframework.studio.ui.subject;

import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** An entity that is not a player: a row of equipment and an info item, its sections below. */
final class MobView implements SubjectView {
    /** What a mob wears and holds, in the order of its row. */
    private static final List<EquipmentSlot> EQUIPMENT = List.of(
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.BODY, EquipmentSlot.OFF_HAND, EquipmentSlot.HAND);

    @Override
    public Shape shape(Optional<SubjectState> state) {
        return Shape.chestFor(Slots.ROW + ContainerView.slots(state));
    }

    @Override
    public ItemStack[] layout(
            Locale locale, Optional<RecordedEntity> entity, Optional<SubjectState> state, int size) {
        ItemStack[] slots = new ItemStack[size];
        Map<EquipmentSlot, ItemStack> worn = SubjectInfo.equipment(entity, state);
        for (int slot = 0; slot < EQUIPMENT.size(); slot++) {
            slots[slot] = worn.get(EQUIPMENT.get(slot));
        }
        slots[SubjectInfo.SLOT] = SubjectInfo.of(locale, entity, state);
        int next = Slots.ROW;
        for (SubjectState.Section section : state.map(SubjectState::sections).orElse(List.of())) {
            next = Slots.place(slots, next, section.items(), size - next);
        }
        return slots;
    }
}
