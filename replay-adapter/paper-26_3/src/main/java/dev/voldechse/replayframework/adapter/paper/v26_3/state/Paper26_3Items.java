package dev.voldechse.replayframework.adapter.paper.v26_3.state;

import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayItems;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.bukkit.craftbukkit.CraftEquipmentSlot;
import org.bukkit.craftbukkit.inventory.CraftItemStack;

/** What the aspects share for handling items. */
final class Paper26_3Items {

    private Paper26_3Items() {
    }

    static long signature(List<ItemStack> items) {
        long signature = 1L;
        for (ItemStack item : items) {
            signature = 31L * signature + ItemStack.hashItemAndComponents(item);
            signature = 31L * signature + item.getCount();
        }
        return signature;
    }

    static List<ItemStack> copies(List<ItemStack> items) {
        List<ItemStack> copies = new ArrayList<>(items.size());
        items.forEach(item -> copies.add(item.copy()));
        return copies;
    }

    static ItemStack[] empty(int size) {
        ItemStack[] items = new ItemStack[size];
        Arrays.fill(items, ItemStack.EMPTY);
        return items;
    }

    static List<org.bukkit.inventory.ItemStack> bukkit(ItemStack[] items) {
        List<org.bukkit.inventory.ItemStack> converted = new ArrayList<>(items.length);
        for (ItemStack item : items) {
            converted.add(CraftItemStack.asBukkitCopy(Paper26_3ReplayItems.replay(item)));
        }
        return Collections.unmodifiableList(converted);
    }

    static Map<org.bukkit.inventory.EquipmentSlot, org.bukkit.inventory.ItemStack> bukkit(
            Map<EquipmentSlot, ItemStack> equipment) {
        Map<org.bukkit.inventory.EquipmentSlot, org.bukkit.inventory.ItemStack> converted =
                new EnumMap<>(org.bukkit.inventory.EquipmentSlot.class);
        equipment.forEach((slot, item) -> {
            if (!item.isEmpty()) {
                converted.put(CraftEquipmentSlot.getSlot(slot), CraftItemStack.asBukkitCopy(Paper26_3ReplayItems.replay(item)));
            }
        });
        return converted;
    }
}
