package dev.voldechse.replayframework.studio.viewer;

import dev.voldechse.replayframework.studio.viewer.snapshot.ItemCodec;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/** Material and amount only; MockBukkit cannot serialize items as bytes. */
final class TestItemCodec implements ItemCodec {

    static final TestItemCodec INSTANCE = new TestItemCodec();

    @Override
    public String encode(ItemStack item) {
        return item.getType().name() + ":" + item.getAmount();
    }

    @Override
    public ItemStack decode(String encoded) {
        String[] parts = encoded.split(":");
        return new ItemStack(Material.valueOf(parts[0]), Integer.parseInt(parts[1]));
    }
}
