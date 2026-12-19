package dev.voldechse.replayframework.adapter.paper.v26_3.checkpoint;

import dev.voldechse.replayframework.adapter.paper.v26_3.argus.Paper26_3Maps;
import dev.voldechse.replayframework.adapter.paper.v26_3.argus.Paper26_3Scoreboard;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.adapter.paper.argus.BossBarRegistry;
import dev.voldechse.replayframework.adapter.paper.v26_3.argus.Paper26_3BossBars;
import dev.voldechse.replayframework.adapter.paper.v26_3.argus.Paper26_3PlayerList;
import dev.voldechse.replayframework.adapter.paper.argus.WatchValue;
import dev.voldechse.replayframework.adapter.paper.v26_3.argus.Paper26_3AmbientValues;
import dev.voldechse.replayframework.adapter.paper.v26_3.argus.Paper26_3BlockStates;
import dev.voldechse.replayframework.adapter.paper.v26_3.argus.Paper26_3SubjectStates;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointCoverage;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot;
import dev.voldechse.replayframework.adapter.paper.checkpoint.ChunkRef;
import dev.voldechse.replayframework.adapter.paper.checkpoint.DetachedWorld;
import dev.voldechse.replayframework.adapter.paper.checkpoint.EntitySelection;
import dev.voldechse.replayframework.adapter.paper.checkpoint.PacketBlueprint;
import dev.voldechse.replayframework.adapter.paper.checkpoint.ScopeMembership;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundSetSimulationDistancePacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ClientboundProjectilePowerPacket;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.chunk.LevelChunk;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;

/**
 * Reads the live Paper 26.3 world for a checkpoint and turns it into native,
 * detached packet values. The spreading over ticks belongs to the
 * {@link dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshotter}.
 */
public final class Paper26_3SnapshotProvider implements DetachedWorld {

    private final Server server;
    private final BossBarRegistry bossBars;

    /** Creates a provider that also restores the active boss bars of a world. */
    public Paper26_3SnapshotProvider(Server server, BossBarRegistry bossBars) {
        this.server = Objects.requireNonNull(server, "server");
        this.bossBars = Objects.requireNonNull(bossBars, "bossBars");
    }

    @Override
    public CheckpointCoverage coverage() {
        return Paper26_3CheckpointCoverage.COVERAGE;
    }

    @Override
    public Opening open(RecordingScope scope, ScoreboardSource scoreboard, List<ChunkRef> chunks) {
        Map<String, Set<ChunkCoordinate>> selectedByWorld = new HashMap<>();
        for (ChunkRef chunk : chunks) {
            selectedByWorld.computeIfAbsent(chunk.worldKey(), ignored -> new HashSet<>())
                    .add(new ChunkCoordinate(chunk.x(), chunk.z()));
        }

        List<PacketBlueprint> packets = new ArrayList<>();
        List<CheckpointSnapshot.Subject> subjects = new ArrayList<>();
        for (Map.Entry<String, Set<ChunkCoordinate>> entry : selectedByWorld.entrySet()) {
            String worldKey = entry.getKey();
            ServerLevel level = handle(worldKey);
            Set<ChunkCoordinate> selected = entry.getValue();
            Paper26_3SubjectStates
                    .snapshot(level, entity -> selected.contains(new ChunkCoordinate(
                            entity.chunkPosition().x(), entity.chunkPosition().z())))
                    .forEach(subject -> subjects.add(new CheckpointSnapshot.Subject(
                            subject.subject(), List.<Object>copyOf(subject.packets()))));
            addGlobalPackets(packets, level, worldKey, scope);
            addEntityPackets(packets, level, worldKey, selected);
        }
        if (!selectedByWorld.isEmpty() || !server.getWorlds().isEmpty()) {
            // The player list belongs to no world; a checkpoint files it under one.
            String listWorld = selectedByWorld.isEmpty()
                    ? server.getWorlds().getFirst().getKey().toString()
                    : selectedByWorld.keySet().stream().min(String::compareTo).orElseThrow();
            addValue(packets, new Paper26_3PlayerList(), listWorld);
            addValue(packets, new Paper26_3Scoreboard(() -> scope, scoreboard), listWorld);
        }
        // A dimension change can put a player outside every selected chunk for one
        // barrier; that player's state still belongs to the checkpoint.
        Set<UUID> recorded = new HashSet<>();
        for (CheckpointSnapshot.Subject subject : subjects) {
            recorded.add(subject.subject().subject().id());
        }
        for (CheckpointSnapshot.Subject subject : onlinePlayerStates(scope)) {
            if (recorded.add(subject.subject().subject().id())) {
                subjects.add(subject);
            }
        }
        return new Opening(packets, subjects);
    }

    @Override
    public ChunkState chunk(ChunkRef ref) {
        ServerLevel level = handle(ref.worldKey());
        LevelChunk chunk = level.getChunkIfLoaded(ref.x(), ref.z());
        if (chunk == null) {
            return null;
        }
        List<PacketBlueprint> packets = new ArrayList<>();
        packets.add(blueprint(
                new ClientboundLevelChunkWithLightPacket(
                        chunk,
                        level.getLightEngine(),
                        new java.util.BitSet(),
                        new java.util.BitSet(),
                        // The checkpoint holds the world, not what anti-xray shows a client.
                        false),
                PacketCheckpointFamily.CHUNK_LIGHT,
                ref.worldKey(),
                "chunk:" + ref.x() + "," + ref.z()));
        chunk.getBlockEntities().values().stream()
                .map(net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket::create)
                .forEach(packet -> packets.add(blueprint(
                        packet,
                        PacketCheckpointFamily.BLOCK_ENTITY,
                        ref.worldKey(),
                        "block:" + packet.getPos().getX() + ","
                                + packet.getPos().getY() + "," + packet.getPos().getZ())));
        return new ChunkState(packets, List.<Object>copyOf(Paper26_3BlockStates.snapshot(chunk)));
    }

    private record ChunkCoordinate(int x, int z) {
    }

    private List<CheckpointSnapshot.Subject> onlinePlayerStates(RecordingScope scope) {
        List<CheckpointSnapshot.Subject> states = new ArrayList<>();
        for (ServerPlayer player : net.minecraft.server.MinecraftServer.getServer()
                .getPlayerList().getPlayers()) {
            String world = player.level().dimension().identifier().toString();
            if (!ScopeMembership.contains(
                    scope, world, player.getX(), player.getY(), player.getZ())) {
                continue;
            }
            Paper26_3SubjectStates.snapshotPlayer(player).ifPresent(subject ->
                    states.add(new CheckpointSnapshot.Subject(
                            subject.subject(), List.<Object>copyOf(subject.packets()))));
        }
        return List.copyOf(states);
    }

    private void addGlobalPackets(
            List<PacketBlueprint> packets,
            ServerLevel level,
            String worldKey,
            RecordingScope scope) {
        List<WatchValue<?>> values = new ArrayList<>(Paper26_3AmbientValues.of(level));
        values.add(new Paper26_3BossBars(level, () -> scope, bossBars));
        values.add(new Paper26_3Maps(level, () -> scope, 1L));
        values.forEach(value -> addValue(packets, value, worldKey));
        // PlayerList owns one server-wide value; include it in every world's scoped state.
        packets.add(blueprint(
                new ClientboundSetSimulationDistancePacket(
                        level.getServer().getPlayerList().getSimulationDistance()),
                PacketCheckpointFamily.GLOBAL_STATE,
                worldKey,
                "simulation-distance"));
    }

    private static void addValue(List<PacketBlueprint> packets, WatchValue<?> value, String worldKey) {
        List<Object> current = value.current();
        for (int index = 0; index < current.size(); index++) {
            packets.add(blueprint(
                    (Packet<?>) current.get(index), value.family(), worldKey, value.key() + ":" + index));
        }
    }

    private void addEntityPackets(
            List<PacketBlueprint> packets,
            ServerLevel level,
            String worldKey,
            Set<ChunkCoordinate> chunks) {
        List<Entity> entities = new ArrayList<>();
        level.getAllEntities().forEach(entities::add);
        Map<Integer, EntitySelection.Relation> relations = new LinkedHashMap<>();
        Map<Integer, List<Integer>> leashedByHolder = new HashMap<>();
        Set<Integer> selected = new HashSet<>();
        for (Entity entity : entities) {
            ChunkCoordinate coordinate = new ChunkCoordinate(
                    Math.floorDiv((int) Math.floor(entity.getX()), 16),
                    Math.floorDiv((int) Math.floor(entity.getZ()), 16));
            if (chunks.contains(coordinate)) {
                selected.add(entity.getId());
            }
            Integer vehicle = entity.getVehicle() == null ? null : entity.getVehicle().getId();
            List<Integer> passengers = entity.getPassengers().stream()
                    .map(Entity::getId)
                    .toList();
            Integer leashHolder = entity instanceof net.minecraft.world.entity.Leashable leashable
                            && leashable.getLeashHolder() != null
                    ? leashable.getLeashHolder().getId()
                    : null;
            relations.put(entity.getId(), new EntitySelection.Relation(
                    entity.getId(), vehicle, passengers, leashHolder, List.of()));
            if (leashHolder != null) {
                leashedByHolder.computeIfAbsent(leashHolder, ignored -> new ArrayList<>())
                        .add(entity.getId());
            }
        }
        relations.replaceAll((id, relation) ->
                relation.leashed(leashedByHolder.getOrDefault(id, List.of())));
        Set<Integer> included = EntitySelection.include(selected, relations.values());
        for (Entity entity : entities) {
            if (!included.contains(entity.getId())) {
                continue;
            }
            String targetKey = "entity:" + entity.getId();
            packets.add(blueprint(
                    entity.getAddEntityPacket(new SnapshotServerEntity(level, entity)),
                    PacketCheckpointFamily.ENTITY_SPAWN,
                    worldKey,
                    targetKey));

            List<net.minecraft.network.syncher.SynchedEntityData.DataValue<?>> metadata =
                    entity.getEntityData().getNonDefaultValues();
            if (metadata != null && !metadata.isEmpty()) {
                packets.add(blueprint(
                        new ClientboundSetEntityDataPacket(entity.getId(), List.copyOf(metadata)),
                        PacketCheckpointFamily.ENTITY_METADATA,
                        worldKey,
                        targetKey));
            }
            if (entity instanceof AbstractHurtingProjectile projectile) {
                packets.add(blueprint(
                        new ClientboundProjectilePowerPacket(
                                projectile.getId(), projectile.accelerationPower),
                        PacketCheckpointFamily.ENTITY_METADATA,
                        worldKey,
                        targetKey + ":projectile-power"));
            }
            if (entity instanceof LivingEntity living) {
                var attributes = living.getAttributes().getSyncableAttributes();
                if (!attributes.isEmpty()) {
                    packets.add(blueprint(
                            new ClientboundUpdateAttributesPacket(entity.getId(), attributes),
                            PacketCheckpointFamily.ENTITY_METADATA,
                            worldKey,
                            targetKey + ":attributes"));
                }
            }
            if (entity instanceof net.minecraft.world.entity.Leashable leashable
                    && leashable.getLeashHolder() != null) {
                packets.add(blueprint(
                        new net.minecraft.network.protocol.game.ClientboundSetEntityLinkPacket(
                                entity, leashable.getLeashHolder()),
                        PacketCheckpointFamily.PASSENGERS,
                        worldKey,
                        targetKey + ":leash"));
            }
            if (!entity.getPassengers().isEmpty()) {
                packets.add(blueprint(
                        new ClientboundSetPassengersPacket(entity),
                        PacketCheckpointFamily.PASSENGERS,
                        worldKey,
                        targetKey));
            }
            if (entity instanceof LivingEntity living) {
                List<com.mojang.datafixers.util.Pair<EquipmentSlot, ItemStack>> equipment =
                        new ArrayList<>();
                for (EquipmentSlot slot : EquipmentSlot.VALUES) {
                    ItemStack item = living.getItemBySlot(slot);
                    if (!item.isEmpty()) {
                        equipment.add(com.mojang.datafixers.util.Pair.of(slot, item.copy()));
                    }
                }
                if (!equipment.isEmpty()) {
                    packets.add(blueprint(
                            new ClientboundSetEquipmentPacket(entity.getId(), equipment),
                            PacketCheckpointFamily.EQUIPMENT,
                            worldKey,
                            targetKey));
                }
                for (net.minecraft.world.effect.MobEffectInstance effect : living.getActiveEffects()) {
                    packets.add(blueprint(
                            new ClientboundUpdateMobEffectPacket(entity.getId(), effect, true),
                            PacketCheckpointFamily.RUNNING_EFFECT,
                            worldKey,
                            targetKey + ":effect"));
                }
            }
        }
    }


    /**
     * Supplies the context required by entity-specific spawn packet
     * factories without connecting the snapshot to tracking players.
     */
    private static final class SnapshotServerEntity extends ServerEntity {
        private SnapshotServerEntity(ServerLevel level, Entity entity) {
            // Paper 26.3 takes the update interval as an object; periodic(1) is
            // the 26.2 interval of 1 tick.
            super(level, entity, net.minecraft.world.entity.UpdateInterval.periodic(1), false, new Synchronizer() {
                @Override
                public void sendToTrackingPlayers(Packet<? super ClientGamePacketListener> packet) {
                }

                @Override
                public void sendToTrackingPlayersAndSelf(Packet<? super ClientGamePacketListener> packet) {
                }

                @Override
                public void sendToTrackingPlayersFiltered(
                        Packet<? super ClientGamePacketListener> packet,
                        java.util.function.Predicate<ServerPlayer> predicate) {
                }
            }, Set.of());
        }
    }

    private static PacketBlueprint blueprint(
            Packet<?> packet,
            PacketCheckpointFamily family,
            String worldKey,
            String targetKey) {
        String descriptor = "play.clientbound." + packet.type().id();
        return new PacketBlueprint(
                descriptor,
                family,
                worldKey,
                targetKey,
                packet);
    }

    private World world(String worldKey) {
        net.kyori.adventure.key.Key key = net.kyori.adventure.key.Key.key(worldKey);
        return Objects.requireNonNull(server.getWorld(key), "Paper world " + worldKey);
    }

    private ServerLevel handle(String worldKey) {
        World world = world(worldKey);
        if (!(world instanceof CraftWorld craftWorld)) {
            throw new IllegalStateException("Paper world is not a CraftWorld");
        }
        return craftWorld.getHandle();
    }
}
