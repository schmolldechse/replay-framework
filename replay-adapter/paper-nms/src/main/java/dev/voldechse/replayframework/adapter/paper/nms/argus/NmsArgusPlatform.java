package dev.voldechse.replayframework.adapter.paper.nms.argus;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.paper.argus.eye.ArgusEye;
import dev.voldechse.replayframework.adapter.paper.argus.eye.EyeSpec;
import dev.voldechse.replayframework.adapter.paper.argus.eye.PlayerAnchor;
import dev.voldechse.replayframework.adapter.paper.argus.platform.ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.argus.platform.BlockSample;
import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.argus.value.BossBarRegistry;
import dev.voldechse.replayframework.adapter.paper.argus.value.WatchValue;
import dev.voldechse.replayframework.adapter.paper.nms.argus.eye.NmsArgusEye;
import dev.voldechse.replayframework.adapter.paper.nms.argus.state.NmsBlockStates;
import dev.voldechse.replayframework.adapter.paper.nms.argus.state.NmsSubjectStates;
import dev.voldechse.replayframework.adapter.paper.nms.argus.value.NmsAmbientValues;
import dev.voldechse.replayframework.adapter.paper.nms.argus.value.NmsBossBars;
import dev.voldechse.replayframework.adapter.paper.nms.argus.value.NmsMaps;
import dev.voldechse.replayframework.adapter.paper.nms.argus.value.NmsPlayerList;
import dev.voldechse.replayframework.adapter.paper.nms.argus.value.NmsScoreboard;
import dev.voldechse.replayframework.adapter.paper.nms.state.NmsEffects;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;
import org.spigotmc.SpigotWorldConfig;

/** Paper implementation of everything Argus needs from the server. */
public final class NmsArgusPlatform implements ArgusPlatform {

    /** Entities below the void damage height or above every build limit are not worth a recording. */
    private static final double LOWEST_ENTITY_Y = -2048.0D;
    private static final double HIGHEST_ENTITY_Y = 2048.0D;

    private static final String TYPE_PREFIX = "play.clientbound.";

    private final BossBarRegistry bossBars;
    private final ClientboundPacketDefinitionCatalog<?> definitions;

    /**
     * @param bossBars the boss bars plugins and the server show
     * @param definitions the packets of the version
     */
    public NmsArgusPlatform(BossBarRegistry bossBars, ClientboundPacketDefinitionCatalog<?> definitions) {
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.bossBars = Objects.requireNonNull(bossBars, "bossBars");
    }

    @Override
    public ArgusEye openEye(EyeSpec spec, Consumer<Object> packets) {
        return NmsArgusEye.open(
                level(spec.world()), spec.x(), spec.y(), spec.z(), spec.viewDistance(), packets);
    }

    @Override
    public List<Object> unbundle(Object packet) {
        return unbundlePacket(packet);
    }

    /** The packets of a bundle, or the packet itself. */
    public static List<Object> unbundlePacket(Object packet) {
        if (packet instanceof ClientboundBundlePacket bundle) {
            List<Object> parts = new ArrayList<>();
            bundle.subPackets().forEach(parts::add);
            return parts;
        }
        return List.of(packet);
    }

    @Override
    public Optional<ClientboundPacketDefinition<?>> definition(Object packet) {
        if (!(packet instanceof Packet<?> nativePacket) || nativePacket.type() == null) {
            return Optional.empty();
        }
        return definitions.find(TYPE_PREFIX + nativePacket.type().id())
                .map(definition -> (ClientboundPacketDefinition<?>) definition);
    }

    @Override
    public Object forgetChunk(int chunkX, int chunkZ) {
        return new ClientboundForgetLevelChunkPacket(new ChunkPos(chunkX, chunkZ));
    }

    @Override
    public Object removeEntities(int[] entityIds) {
        return new ClientboundRemoveEntitiesPacket(entityIds);
    }

    @Override
    public List<Object> effects(String world, int entityId) {
        Entity entity = level(world).getEntity(entityId);
        return entity == null ? List.of() : NmsEffects.active(entityId, NmsEffects.of(entity));
    }

    @Override
    public int trackingRangeBlocks(String world) {
        SpigotWorldConfig config = level(world).spigotConfig;
        int smallest = Math.min(
                Math.min(config.playerTrackingRange, config.animalTrackingRange),
                Math.min(config.monsterTrackingRange, config.miscTrackingRange));
        return Math.min(smallest, Math.min(config.displayTrackingRange, config.otherTrackingRange));
    }

    @Override
    public List<WatchValue<?>> worldValues(String world, Supplier<Coverage> coverage) {
        ServerLevel level = level(world);
        List<WatchValue<?>> values = new ArrayList<>(NmsAmbientValues.of(level));
        values.add(new NmsBossBars(level, coverage, bossBars));
        values.add(new NmsMaps(level, coverage));
        return values;
    }

    @Override
    public List<WatchValue<?>> serverValues(Supplier<Coverage> coverage, ScoreboardSource scoreboard) {
        return List.of(new NmsPlayerList(), new NmsScoreboard(coverage, scoreboard));
    }

    @Override
    public List<PlayerAnchor> players() {
        List<PlayerAnchor> players = new ArrayList<>();
        for (ServerPlayer player : MinecraftServer.getServer().getPlayerList().getPlayers()) {
            players.add(new PlayerAnchor(
                    player.getUUID(),
                    player.level().getWorld().getKey().asString(),
                    player.getX(),
                    player.getY(),
                    player.getZ(),
                    player.isAlive(),
                    // Paper's per-player send distance: what this player receives.
                    player.getBukkitEntity().getSendViewDistance()));
        }
        return players;
    }

    @Override
    public List<SubjectSample> subjects(String world, Collection<Coverage.Area> areas, Predicate<Object> changed) {
        List<AABB> boxes = new ArrayList<>(areas.size());
        for (Coverage.Area area : areas) {
            boxes.add(new AABB(
                    area.minX(), LOWEST_ENTITY_Y, area.minZ(),
                    area.maxX() + 1.0D, HIGHEST_ENTITY_Y, area.maxZ() + 1.0D));
        }
        return NmsSubjectStates.samples(level(world), boxes, changed);
    }

    @Override
    public java.util.Optional<List<BlockSample>> blockStates(
            String world, int chunkX, int chunkZ) {
        NamespacedKey key = NamespacedKey.fromString(world);
        World loaded = key == null ? null : Bukkit.getWorld(key);
        return loaded == null
                ? java.util.Optional.empty()
                : NmsBlockStates.samples(level(world), chunkX, chunkZ);
    }

    @Override
    public java.util.Optional<BlockSample> blockState(
            String world, BlockPosition position) {
        NamespacedKey key = NamespacedKey.fromString(world);
        World loaded = key == null ? null : Bukkit.getWorld(key);
        return loaded == null
                ? java.util.Optional.empty()
                : NmsBlockStates.sample(level(world), position);
    }

    @Override
    public boolean chunkLoaded(String world, int chunkX, int chunkZ) {
        NamespacedKey key = NamespacedKey.fromString(world);
        World loaded = key == null ? null : Bukkit.getWorld(key);
        return loaded != null && level(world).getChunkSource().getChunkNow(chunkX, chunkZ) != null;
    }

    @Override
    public Object blockStateRemoved(BlockPosition position) {
        return NmsBlockStates.removed(position);
    }

    private static ServerLevel level(String worldKey) {
        NamespacedKey key = NamespacedKey.fromString(worldKey);
        World world = key == null ? null : Bukkit.getWorld(key);
        if (world == null) {
            throw new IncompatibleAdapterException("Argus world is not loaded: " + worldKey);
        }
        return ((CraftWorld) world).getHandle();
    }
}
