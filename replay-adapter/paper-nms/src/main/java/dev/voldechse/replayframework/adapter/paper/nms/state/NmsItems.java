package dev.voldechse.replayframework.adapter.paper.nms.state;

import dev.voldechse.replayframework.adapter.paper.state.Signature;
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

/** What the states of subjects and blocks share for handling items. */
public final class NmsItems {

    private NmsItems() {
    }

    /** The signature of items in their slots, such as the ones of a container. */
    public static long signature(Iterable<ItemStack> items) {
        long signature = Signature.EMPTY;
        for (ItemStack item : items) {
            signature = Signature.with(signature, ItemStack.hashItemAndComponents(item));
            signature = Signature.with(signature, item.getCount());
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
            converted.add(CraftItemStack.asBukkitCopy(NmsReplayItems.replay(item)));
        }
        return Collections.unmodifiableList(converted);
    }

    static Map<org.bukkit.inventory.EquipmentSlot, org.bukkit.inventory.ItemStack> bukkit(
            Map<EquipmentSlot, ItemStack> equipment) {
        Map<org.bukkit.inventory.EquipmentSlot, org.bukkit.inventory.ItemStack> converted =
                new EnumMap<>(org.bukkit.inventory.EquipmentSlot.class);
        equipment.forEach((slot, item) -> {
            if (!item.isEmpty()) {
                converted.put(CraftEquipmentSlot.getSlot(slot), CraftItemStack.asBukkitCopy(NmsReplayItems.replay(item)));
            }
        });
        return converted;
    }
}
