package dev.voldechse.replayframework.studio.ui.subject;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import dev.voldechse.replayframework.api.replay.content.SubjectState;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import net.kyori.adventure.key.Key;
import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

/** The menus of recorded subjects: which kind of menu they need and what lies in which slot. */
class SubjectViewsMockBukkitTest {
    private static final Locale LOCALE = Locale.ENGLISH;

    @BeforeEach
    void setUp() {
        MockBukkit.mock();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private static List<ItemStack> items(int count) {
        List<ItemStack> items = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            items.add(new ItemStack(Material.STONE));
        }
        return items;
    }

    private static Optional<SubjectState> container(int slots) {
        return Optional.of(SubjectState.builder()
                .put(SubjectState.CONTAINER, new SubjectState.Section(SubjectState.CONTAINER.id(), items(slots), OptionalInt.empty()))
                .build());
    }

    private static Optional<SubjectState> player() {
        return Optional.of(SubjectState.builder()
                .put(SubjectState.INVENTORY, new SubjectState.Section(SubjectState.INVENTORY.id(), items(27), OptionalInt.empty()))
                .put(SubjectState.HOTBAR, new SubjectState.Section(SubjectState.HOTBAR.id(), items(9), OptionalInt.of(2)))
                .build());
    }

    private static Shape shapeOf(String block, int slots) {
        return SubjectViews.container(Key.key("minecraft:" + block)).shape(container(slots));
    }

    @Test
    void aContainerOpensAsTheMenuOfItsBlock() {
        assertEquals(new Shape(InventoryType.FURNACE, 3), shapeOf("furnace", 3));
        assertEquals(new Shape(InventoryType.BLAST_FURNACE, 3), shapeOf("blast_furnace", 3));
        assertEquals(new Shape(InventoryType.HOPPER, 5), shapeOf("hopper", 5));
        assertEquals(new Shape(InventoryType.DROPPER, 9), shapeOf("dropper", 9));
        assertEquals(new Shape(InventoryType.BREWING, 5), shapeOf("brewing_stand", 5));
        assertEquals(new Shape(InventoryType.SHULKER_BOX, 27), shapeOf("red_shulker_box", 27));
    }

    @Test
    void aChestHasAsManyRowsAsItHasSlots() {
        assertEquals(Shape.chest(3), shapeOf("chest", 27));
        assertEquals(Shape.chest(6), shapeOf("chest", 54));
        assertEquals(Shape.chest(3), shapeOf("barrel", 27));
    }

    @Test
    void aBlockWhoseSlotsDoNotFitItsMenuIsAChest() {
        assertEquals(Shape.chest(1), shapeOf("furnace", 4));
        assertEquals(Shape.chest(3), SubjectViews.container(Key.key("minecraft:chest")).shape(Optional.empty()));
    }

    @Test
    void aContainerHoldsItsContentInOrderAndNothingElse() {
        ItemStack[] slots = SubjectViews.container(Key.key("minecraft:chest"))
                .layout(LOCALE, Optional.empty(), container(5), 27);
        for (int slot = 0; slot < 5; slot++) {
            assertEquals(Material.STONE, slots[slot].getType());
        }
        for (int slot = 5; slot < 27; slot++) {
            assertNull(slots[slot], "slot " + slot);
        }
    }

    @Test
    void aPlayerHasSixRows() {
        assertEquals(Shape.chest(6), SubjectViews.entity(player()).shape(player()));
    }

    @Test
    void aPlayerIsLaidOutLikeAnInventoryViewer() {
        ItemStack[] slots = SubjectViews.entity(player()).layout(LOCALE, Optional.empty(), player(), 54);
        // Equipment is empty, so row 1 shows what belongs there.
        for (int slot = 0; slot < 5; slot++) {
            assertEquals(Material.GRAY_STAINED_GLASS_PANE, slots[slot].getType(), "slot " + slot);
        }
        assertNull(slots[5]);
        assertEquals(Material.BOOK, slots[8].getType());
        assertEquals(Material.STONE, slots[9].getType());
        assertEquals(Material.STONE, slots[35].getType());
        assertEquals(Material.STONE, slots[36].getType());
        assertEquals(Material.STONE, slots[44].getType());
        assertEquals(Material.LIME_STAINED_GLASS_PANE, slots[47].getType());
        assertNull(slots[45]);
        assertNull(slots[46]);
    }

    @Test
    void aMobHasARowOfEquipmentAndItsSectionsBelow() {
        Optional<SubjectState> state = container(10);
        assertSame(SubjectViews.entity(Optional.empty()), SubjectViews.entity(state));
        assertEquals(Shape.chest(1), SubjectViews.entity(Optional.empty()).shape(Optional.empty()));
        assertEquals(Shape.chest(3), SubjectViews.entity(state).shape(state));
        ItemStack[] slots = SubjectViews.entity(state).layout(LOCALE, Optional.empty(), state, 27);
        assertNotNull(slots[8]);
        assertEquals(Material.BOOK, slots[8].getType());
        assertEquals(Material.STONE, slots[9].getType());
        assertEquals(Material.STONE, slots[18].getType());
        assertNull(slots[19]);
    }
}
