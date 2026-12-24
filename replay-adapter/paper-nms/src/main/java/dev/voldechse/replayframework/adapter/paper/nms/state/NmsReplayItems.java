package dev.voldechse.replayframework.adapter.paper.nms.state;

import dev.voldechse.replayframework.adapter.paper.playback.ReplayIdentityMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.maps.MapId;

/** Items as a replay viewer gets them: a filled map refers to the replay's map. */
public final class NmsReplayItems {

    private NmsReplayItems() {
    }

    /** The item itself, or a copy that refers to the replay's map. */
    public static ItemStack replay(ItemStack item) {
        MapId map = item.get(DataComponents.MAP_ID);
        if (map == null) {
            return item;
        }
        ItemStack copy = item.copy();
        copy.set(DataComponents.MAP_ID, new MapId(ReplayIdentityMap.replayMapId(map.id())));
        return copy;
    }
}
