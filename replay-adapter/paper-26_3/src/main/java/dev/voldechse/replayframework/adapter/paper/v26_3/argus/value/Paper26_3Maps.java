package dev.voldechse.replayframework.adapter.paper.v26_3.argus.value;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.paper.argus.value.MapValue;
import dev.voldechse.replayframework.adapter.paper.v26_3.argus.eye.Paper26_3ArgusEye;
import io.papermc.paper.adventure.PaperAdventure;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.craftbukkit.map.CraftMapCursor;
import org.bukkit.craftbukkit.map.RenderData;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.map.MapCursor;

/** The maps of a Paper 26.3 level. */
public final class Paper26_3Maps extends MapValue {

    /** One identity, so that renderers keep one canvas for it. */
    private static final UUID VIEWER = UUID.nameUUIDFromBytes(
            "replay-framework:map-viewer".getBytes(StandardCharsets.UTF_8));

    private final ServerLevel level;
    private final Supplier<Coverage> coverage;
    private ServerPlayer viewer;

    public Paper26_3Maps(ServerLevel level, Supplier<Coverage> coverage) {
        this.level = Objects.requireNonNull(level, "level");
        this.coverage = Objects.requireNonNull(coverage, "coverage");
    }

    @Override
    protected SortedMap<Integer, State> scan() {
        Set<Integer> referenced = new HashSet<>();
        Coverage area = coverage.get();
        String world = level.dimension().identifier().toString();
        for (Entity entity : level.getAllEntities()) {
            if (area.contains(world, entity.getX(), entity.getZ())) {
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
            maps.put(id, drawn(data));
        }
        return maps;
    }

    /**
     * The map as the server draws it for a player, with what plugin renderers
     * paint, which the map's own data does not hold.
     */
    private State drawn(MapItemSavedData data) {
        if (viewer == null) {
            viewer = Paper26_3ArgusEye.observer(level, VIEWER, new Paper26_3ArgusEye.ObserverConnection(packet -> {
            }));
        }
        RenderData drawn = data.mapView.render(viewer.getBukkitEntity());
        List<Object> decorations = new ArrayList<>();
        for (MapCursor cursor : drawn.cursors) {
            if (cursor.isVisible()) {
                decorations.add(new MapDecoration(
                        CraftMapCursor.CraftType.bukkitToMinecraftHolder(cursor.getType()),
                        cursor.getX(),
                        cursor.getY(),
                        cursor.getDirection(),
                        Optional.ofNullable(PaperAdventure.asVanilla(cursor.caption()))));
            }
        }
        return new State(data.scale, data.locked, decorations, drawn.buffer.clone());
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
    private static Set<Long> chunks(Coverage coverage, String world) {
        Set<Long> chunks = new HashSet<>();
        for (Coverage.Area area : coverage.areas(world)) {
            for (int x = area.minX() >> 4; x <= area.maxX() >> 4; x++) {
                for (int z = area.minZ() >> 4; z <= area.maxZ() >> 4; z++) {
                    chunks.add(ChunkPos.pack(x, z));
                }
            }
        }
        return chunks;
    }
}
