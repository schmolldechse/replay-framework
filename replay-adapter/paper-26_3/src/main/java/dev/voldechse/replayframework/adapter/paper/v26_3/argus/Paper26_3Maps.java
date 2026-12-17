package dev.voldechse.replayframework.adapter.paper.v26_3.argus;

import dev.voldechse.replayframework.adapter.paper.argus.MapValue;
import dev.voldechse.replayframework.adapter.paper.checkpoint.ScopeMembership;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.inventory.InventoryHolder;

/** The maps of a Paper 26.3 level. */
public final class Paper26_3Maps extends MapValue {

    private final ServerLevel level;
    private final Supplier<RecordingScope> coverage;

    public Paper26_3Maps(ServerLevel level, Supplier<RecordingScope> coverage, long interval) {
        super(interval);
        this.level = Objects.requireNonNull(level, "level");
        this.coverage = Objects.requireNonNull(coverage, "coverage");
    }

    @Override
    protected SortedMap<Integer, State> scan() {
        Set<Integer> referenced = new HashSet<>();
        RecordingScope area = coverage.get();
        String world = level.dimension().identifier().toString();
        for (Entity entity : level.getAllEntities()) {
            if (ScopeMembership.contains(area, world, entity.getX(), entity.getY(), entity.getZ())) {
                refer(entity, referenced);
            }
        }
        for (long chunk : chunks(area, world)) {
            LevelChunk loaded = level.getChunkIfLoaded(ChunkPos.getX(chunk), ChunkPos.getZ(chunk));
            if (loaded == null) {
                continue;
            }
            for (BlockEntity block : loaded.getBlockEntities().values()) {
                if (block instanceof Container container) {
                    for (int slot = 0; slot < container.getContainerSize(); slot++) {
                        refer(container.getItem(slot), referenced);
                    }
                }
            }
        }
        SortedMap<Integer, State> maps = new TreeMap<>();
        for (int id : referenced) {
            MapItemSavedData data = level.getMapData(new MapId(id));
            if (data == null) {
                continue;
            }
            List<Object> decorations = new ArrayList<>();
            data.getDecorations().forEach(decorations::add);
            maps.put(id, new State(data.scale, data.locked, decorations, data.colors.clone()));
        }
        return maps;
    }

    @Override
    @SuppressWarnings("unchecked")
    protected Object packet(int id, State state, Area area) {
        return new ClientboundMapItemDataPacket(
                new MapId(id),
                state.scale(),
                state.locked(),
                (List<net.minecraft.world.level.saveddata.maps.MapDecoration>) (List<?>) state.decorations(),
                area == null
                        ? null
                        : new MapItemSavedData.MapPatch(
                                area.x(), area.y(), area.width(), area.height(), area.colors()));
    }

    private static void refer(Entity entity, Set<Integer> referenced) {
        if (entity instanceof ItemFrame frame) {
            refer(frame.getItem(), referenced);
        }
        if (entity instanceof LivingEntity living) {
            for (EquipmentSlot slot : EquipmentSlot.VALUES) {
                refer(living.getItemBySlot(slot), referenced);
            }
        }
        // Players, chest minecarts and boats, horses and the like.
        if (entity.getBukkitEntity() instanceof InventoryHolder holder) {
            for (org.bukkit.inventory.ItemStack item : holder.getInventory().getContents()) {
                if (item != null) {
                    refer(CraftItemStack.asNMSCopy(item), referenced);
                }
            }
        }
    }

    private static void refer(ItemStack item, Set<Integer> referenced) {
        MapId map = item.get(DataComponents.MAP_ID);
        if (map != null) {
            referenced.add(map.id());
        }
    }

    /** The chunks of the covered areas of this world. */
    private static Set<Long> chunks(RecordingScope area, String world) {
        Set<Long> chunks = new HashSet<>();
        for (CuboidRegion region : area.regions()) {
            if (!region.world().asString().equals(world)) {
                continue;
            }
            for (int x = region.min().x() >> 4; x <= region.max().x() >> 4; x++) {
                for (int z = region.min().z() >> 4; z <= region.max().z() >> 4; z++) {
                    chunks.add(ChunkPos.pack(x, z));
                }
            }
        }
        return chunks;
    }
}
