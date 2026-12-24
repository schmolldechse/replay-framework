package dev.voldechse.replayframework.adapter.paper.nms.state;

import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class NmsItemsTest {

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    /**
     * A shot takes an arrow and damages the bow in the same tick. The hash of the bow contains the
     * identity hash of the damage component, which differs from one JVM to the next. It decides which
     * changes of count and damage could cancel each other out, so all of them are compared.
     */
    @Test
    void everyCountAndDamageHasItsOwnSignature() {
        Map<Long, String> known = new HashMap<>();
        for (int arrows = 1; arrows <= 16; arrows++) {
            for (int damage = 0; damage < 16; damage++) {
                String items = arrows + " arrows and a bow of damage " + damage;
                String same = known.put(NmsItems.signature(arrowsAndBow(arrows, damage)), items);
                assertNull(same, () -> "the same signature as " + items);
            }
        }
    }

    private static List<ItemStack> arrowsAndBow(int arrows, int damage) {
        ItemStack bow = item(Items.BOW, 1);
        bow.set(DataComponents.DAMAGE, damage);
        return List.of(item(Items.ARROW, arrows), bow);
    }

    private static ItemStack item(Item type, int count) {
        var holder = type.builtInRegistryHolder();
        if (!holder.areComponentsBound()) {
            holder.bindComponents(net.minecraft.core.component.DataComponentMap.EMPTY);
        }
        return new ItemStack(holder, count);
    }
}
