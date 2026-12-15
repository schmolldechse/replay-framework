package dev.voldechse.replayframework.adapter.paper.v26_3.checkpoint;

import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.paper.argus.AmbientValue;
import dev.voldechse.replayframework.adapter.paper.capture.BossBarSnapshot;
import dev.voldechse.replayframework.adapter.paper.v26_3.argus.Paper26_3AmbientValues;
import dev.voldechse.replayframework.adapter.paper.v26_3.argus.Paper26_3SubjectStates;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointCoverage;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot;
import dev.voldechse.replayframework.adapter.paper.checkpoint.EntitySelection;
import dev.voldechse.replayframework.adapter.paper.checkpoint.PacketBlueprint;
import dev.voldechse.replayframework.adapter.paper.checkpoint.ScopeMembership;
import dev.voldechse.replayframework.adapter.paper.checkpoint.SnapshotSource;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import dev.voldechse.replayframework.api.recording.ChunkLoadingPolicy;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.function.Supplier;
import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import io.papermc.paper.adventure.PaperAdventure;
import net.kyori.adventure.bossbar.BossBar;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundSetSimulationDistancePacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundProjectilePowerPacket;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile;
import net.minecraft.world.BossEvent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.chunk.LevelChunk;
import org.bukkit.Chunk;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.craftbukkit.CraftWorld;

/**
 * Resolves a public recording scope on the Paper main thread and turns the
 * selected live state into native, detached checkpoint packet values.
 */
public final class Paper26_3SnapshotProvider
        implements SnapshotSource, AutoCloseable {

    private final MainThreadScheduler scheduler;
    private final Paper26_3WorldAccess worldAccess;
    private final Supplier<CheckpointEncoder.CapturePoint> capturePointSource;
    private boolean closed;

    /** Creates a production provider bound to the owning Paper plugin. */
    public Paper26_3SnapshotProvider(JavaPlugin owner) {
        this(owner, null);
    }

    /** Creates a production provider with the bridge's ordered capture clock. */
    public Paper26_3SnapshotProvider(
            JavaPlugin owner,
            Supplier<CheckpointEncoder.CapturePoint> capturePointSource) {
        this(owner, capturePointSource, (entityId, worldKey, x, y, z) -> {});
    }

    /** Creates a provider that seeds packet-relative positions from checkpoint entities. */
    public Paper26_3SnapshotProvider(
            JavaPlugin owner,
            Supplier<CheckpointEncoder.CapturePoint> capturePointSource,
            EntityPositionSeeder entityPositionSeeder) {
        this(owner, capturePointSource, entityPositionSeeder, worldKey -> List.of());
    }

    /** Creates a provider that also restores the active boss bars of a world. */
    public Paper26_3SnapshotProvider(
            JavaPlugin owner,
            Supplier<CheckpointEncoder.CapturePoint> capturePointSource,
            EntityPositionSeeder entityPositionSeeder,
            Function<String, List<BossBarSnapshot>> bossBars) {
        Objects.requireNonNull(owner, "owner");
        Server server = Objects.requireNonNull(owner.getServer(), "owner.server");
        this.scheduler = new BukkitMainThreadScheduler(owner, server);
        this.worldAccess = new LivePaper26_3WorldAccess(
                server,
                Objects.requireNonNull(entityPositionSeeder, "entityPositionSeeder"),
                Objects.requireNonNull(bossBars, "bossBars"));
        this.capturePointSource = capturePointSource == null
                ? () -> new CheckpointEncoder.CapturePoint(
                        System.nanoTime(), server.getCurrentTick(), Integer.MAX_VALUE)
                : capturePointSource;
    }

    /** Creates an adapter-local provider with explicit thread and world seams. */
    Paper26_3SnapshotProvider(
            MainThreadScheduler scheduler,
            Paper26_3WorldAccess worldAccess) {
        this(scheduler, worldAccess, null);
    }

    Paper26_3SnapshotProvider(
            MainThreadScheduler scheduler,
            Paper26_3WorldAccess worldAccess,
            Supplier<CheckpointEncoder.CapturePoint> capturePointSource) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.worldAccess = Objects.requireNonNull(worldAccess, "worldAccess");
        this.capturePointSource = capturePointSource;
    }

    @Override
    public CheckpointCoverage coverage() {
        return Paper26_3CheckpointCoverage.COVERAGE;
    }

    @Override
    public CompletionStage<CheckpointSnapshot> snapshot(
            CheckpointEncoder.CheckpointRequest request) {
        Objects.requireNonNull(request, "request");
        synchronized (this) {
            if (closed) {
                return CompletableFuture.failedFuture(
                        new IllegalStateException("Paper 26.3 snapshot provider is closed"));
            }
        }
        validateRequest(request);

        try {
            CompletionStage<CompletionStage<CheckpointSnapshot>> planned =
                    scheduler.submit(() -> resolveOnMainThread(request));
            return planned.thenCompose(stage -> Objects.requireNonNull(
                    stage,
                    "world resolution returned null stage"));
        } catch (Throwable failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    @Override
    public void close() {
        synchronized (this) {
            closed = true;
        }
    }

    private CompletionStage<CheckpointSnapshot> resolveOnMainThread(
            CheckpointEncoder.CheckpointRequest request) {
        RecordingScope scope = request.scope();
        List<String> worlds = normalizedWorldKeys(worldAccess.worldKeys());
        Set<String> requestedWorlds = scope.worlds().stream()
                .map(Object::toString)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        Map<String, List<ChunkBounds>> regions = regionsByWorld(scope);

        List<String> selectedWorlds = worlds.stream()
                .filter(world -> requestedWorlds.isEmpty() || requestedWorlds.contains(world))
                .filter(world -> regions.isEmpty() || regions.containsKey(world))
                .toList();

        if (scope.chunkLoadingPolicy() == ChunkLoadingPolicy.LOADED_ONLY) {
            List<ScopedChunk> selectedChunks = new ArrayList<>();
            for (String world : selectedWorlds) {
                for (ChunkCoordinate chunk : worldAccess.loadedChunks(world)) {
                    if (isInsideAnyRegion(world, chunk, regions)) {
                        selectedChunks.add(new ScopedChunk(world, chunk.x(), chunk.z()));
                    }
                }
            }
            selectedChunks.sort(ScopedChunk.ORDER);
            return CompletableFuture.completedFuture(
                    detachSnapshot(scope, List.copyOf(deduplicate(selectedChunks))));
        }

        if (scope.regions().isEmpty()) {
            throw new IllegalArgumentException("PRELOAD_SCOPE requires bounded regions");
        }

        Map<String, List<ChunkCoordinate>> preloadByWorld = new HashMap<>();
        for (String world : selectedWorlds) {
            LinkedHashSet<ChunkCoordinate> chunks = new LinkedHashSet<>();
            for (ChunkBounds bounds : regions.getOrDefault(world, List.of())) {
                for (int x = bounds.minChunkX(); x <= bounds.maxChunkX(); x++) {
                    for (int z = bounds.minChunkZ(); z <= bounds.maxChunkZ(); z++) {
                        chunks.add(new ChunkCoordinate(x, z));
                    }
                }
            }
            List<ChunkCoordinate> ordered = chunks.stream()
                    .sorted(ChunkCoordinate.ORDER)
                    .toList();
            if (!ordered.isEmpty()) {
                preloadByWorld.put(world, ordered);
            }
        }

        List<CompletionStage<Void>> preloads = new ArrayList<>();
        for (Map.Entry<String, List<ChunkCoordinate>> entry : preloadByWorld.entrySet()) {
            preloads.add(Objects.requireNonNull(
                    worldAccess.preload(entry.getKey(), entry.getValue()),
                    "world preload returned null stage"));
        }
        CompletionStage<Void> allPreloads = allOf(preloads);
        List<ScopedChunk> selectedChunks = new ArrayList<>();
        for (Map.Entry<String, List<ChunkCoordinate>> entry : preloadByWorld.entrySet()) {
            for (ChunkCoordinate chunk : entry.getValue()) {
                selectedChunks.add(new ScopedChunk(entry.getKey(), chunk.x(), chunk.z()));
            }
        }
        selectedChunks.sort(ScopedChunk.ORDER);
        List<ScopedChunk> detachedChunks = List.copyOf(selectedChunks);

        return allPreloads.thenCompose(ignored -> scheduler.submit(
                () -> CompletableFuture.completedFuture(
                        detachSnapshot(scope, detachedChunks)))).thenCompose(stage -> stage);
    }

    private CheckpointSnapshot detachSnapshot(
            RecordingScope scope,
            List<ScopedChunk> chunks) {
        CheckpointEncoder.CapturePoint point = capturePointSource == null
                ? null
                : Objects.requireNonNull(
                        capturePointSource.get(), "capturePointSource returned null");
        CheckpointSnapshot snapshot = Objects.requireNonNull(
                worldAccess.snapshot(scope, chunks), "worldAccess returned null snapshot");
        snapshot = includeOnlinePlayerStates(snapshot, worldAccess.onlinePlayerStates(scope));
        return point == null
                ? snapshot
                : new CheckpointSnapshot(
                        java.util.Optional.of(point), snapshot.packets(), snapshot.subjects(), snapshot.blockStates());
    }

    /**
     * Adds the state of online players that the selected chunks did not cover.
     * A dimension change can put a player outside every selected chunk for one
     * barrier; that player's state still belongs to the checkpoint.
     */
    private static CheckpointSnapshot includeOnlinePlayerStates(
            CheckpointSnapshot snapshot,
            List<CheckpointSnapshot.Subject> onlinePlayerStates) {
        if (onlinePlayerStates.isEmpty()) {
            return snapshot;
        }
        Set<UUID> recorded = new HashSet<>();
        for (CheckpointSnapshot.Subject subject : snapshot.subjects()) {
            recorded.add(subject.subject().subject().id());
        }
        List<CheckpointSnapshot.Subject> subjects = new ArrayList<>(snapshot.subjects());
        for (CheckpointSnapshot.Subject subject : onlinePlayerStates) {
            if (recorded.add(subject.subject().subject().id())) {
                subjects.add(subject);
            }
        }
        return new CheckpointSnapshot(
                snapshot.capturePoint(), snapshot.packets(), subjects, snapshot.blockStates());
    }

    private static CompletionStage<Void> allOf(List<CompletionStage<Void>> stages) {
        if (stages.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<?>[] futures = stages.stream()
                .map(CompletionStage::toCompletableFuture)
                .toArray(CompletableFuture[]::new);
        return CompletableFuture.allOf(futures);
    }

    private static List<ScopedChunk> deduplicate(List<ScopedChunk> chunks) {
        return new ArrayList<>(new LinkedHashSet<>(chunks));
    }

    private static Map<String, List<ChunkBounds>> regionsByWorld(RecordingScope scope) {
        Map<String, List<ChunkBounds>> regions = new HashMap<>();
        for (CuboidRegion region : scope.regions()) {
            regions.computeIfAbsent(region.world().toString(), ignored -> new ArrayList<>())
                    .add(ChunkBounds.from(region));
        }
        return regions;
    }

    private static boolean isInsideAnyRegion(
            String world,
            ChunkCoordinate chunk,
            Map<String, List<ChunkBounds>> regions) {
        List<ChunkBounds> bounds = regions.get(world);
        if (bounds == null) {
            return regions.isEmpty();
        }
        return bounds.stream().anyMatch(bound -> bound.contains(chunk));
    }

    private static List<String> normalizedWorldKeys(List<String> worldKeys) {
        Objects.requireNonNull(worldKeys, "worldKeys");
        List<String> normalized = new ArrayList<>(worldKeys.size());
        for (String worldKey : worldKeys) {
            normalized.add(stableText(worldKey, "worldKey"));
        }
        normalized.sort(String::compareTo);
        return List.copyOf(new LinkedHashSet<>(normalized));
    }

    private static void validateRequest(CheckpointEncoder.CheckpointRequest request) {
        if (request.elapsedNanos() < 0L || request.serverTick() < 0L) {
            throw new IllegalArgumentException("checkpoint timing must not be negative");
        }
    }

    private static String stableText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (Character.isWhitespace(character) || Character.isISOControl(character)) {
                throw new IllegalArgumentException(field + " must not contain whitespace or control characters");
            }
        }
        return value;
    }

    @FunctionalInterface
    interface MainThreadScheduler {
        CompletionStage<CompletionStage<CheckpointSnapshot>> submit(
                Supplier<CompletionStage<CheckpointSnapshot>> task);
    }

    interface Paper26_3WorldAccess {
        List<String> worldKeys();

        List<ChunkCoordinate> loadedChunks(String worldKey);

        /** Every online player's profile, detached and ready for a GLOBAL checkpoint. */
        java.util.Optional<ClientboundPlayerInfoUpdatePacket> playerProfiles();

        /** The boss bars active for at least one recipient in this world. */
        List<BossBarSnapshot> activeBossBars(String worldKey);

        /** The detached state of online players that the selected chunks may omit, within the scope. */
        List<CheckpointSnapshot.Subject> onlinePlayerStates(RecordingScope scope);

        CompletionStage<Void> preload(String worldKey, List<ChunkCoordinate> chunks);

        CheckpointSnapshot snapshot(
                RecordingScope scope,
                List<ScopedChunk> chunks);
    }

    @FunctionalInterface
    public interface EntityPositionSeeder {
        void seed(int entityId, String worldKey, double x, double y, double z);
    }

    record ChunkCoordinate(int x, int z) {
        private static final Comparator<ChunkCoordinate> ORDER = Comparator
                .comparingInt(ChunkCoordinate::x)
                .thenComparingInt(ChunkCoordinate::z);
    }

    record ScopedChunk(String worldKey, int x, int z) {
        private static final Comparator<ScopedChunk> ORDER = Comparator
                .comparing(ScopedChunk::worldKey)
                .thenComparingInt(ScopedChunk::x)
                .thenComparingInt(ScopedChunk::z);

        ScopedChunk {
            worldKey = stableText(worldKey, "worldKey");
        }
    }

    private record ChunkBounds(int minChunkX, int maxChunkX, int minChunkZ, int maxChunkZ) {
        private static ChunkBounds from(CuboidRegion region) {
            return new ChunkBounds(
                    Math.floorDiv(region.min().x(), 16),
                    Math.floorDiv(region.max().x(), 16),
                    Math.floorDiv(region.min().z(), 16),
                    Math.floorDiv(region.max().z(), 16));
        }

        private boolean contains(ChunkCoordinate chunk) {
            return chunk.x() >= minChunkX
                    && chunk.x() <= maxChunkX
                    && chunk.z() >= minChunkZ
                    && chunk.z() <= maxChunkZ;
        }
    }

    private static final class BukkitMainThreadScheduler implements MainThreadScheduler {
        private final JavaPlugin owner;
        private final Server server;

        private BukkitMainThreadScheduler(JavaPlugin owner, Server server) {
            this.owner = owner;
            this.server = server;
        }

        @Override
        public CompletionStage<CompletionStage<CheckpointSnapshot>> submit(
                Supplier<CompletionStage<CheckpointSnapshot>> task) {
            Objects.requireNonNull(task, "task");
            CompletableFuture<CompletionStage<CheckpointSnapshot>> result =
                    new CompletableFuture<>();
            Runnable invocation = () -> {
                try {
                    result.complete(task.get());
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            };
            try {
                if (server.isPrimaryThread()) {
                    invocation.run();
                } else {
                    server.getScheduler().runTask(owner, invocation);
                }
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
            return result;
        }
    }

    private static final class LivePaper26_3WorldAccess implements Paper26_3WorldAccess {
        private final Server server;
        private final EntityPositionSeeder entityPositionSeeder;
        private final Function<String, List<BossBarSnapshot>> bossBars;

        private LivePaper26_3WorldAccess(
                Server server,
                EntityPositionSeeder entityPositionSeeder,
                Function<String, List<BossBarSnapshot>> bossBars) {
            this.server = server;
            this.entityPositionSeeder = entityPositionSeeder;
            this.bossBars = bossBars;
        }

        @Override
        public List<String> worldKeys() {
            return server.getWorlds().stream()
                    .map(world -> world.getKey().toString())
                    .toList();
        }

        @Override
        public List<ChunkCoordinate> loadedChunks(String worldKey) {
            World world = world(worldKey);
            return java.util.Arrays.stream(world.getLoadedChunks())
                    .map(chunk -> new ChunkCoordinate(chunk.getX(), chunk.getZ()))
                    .toList();
        }

        @Override
        public java.util.Optional<ClientboundPlayerInfoUpdatePacket> playerProfiles() {
            List<ServerPlayer> players = new ArrayList<>(
                    net.minecraft.server.MinecraftServer.getServer().getPlayerList().getPlayers());
            if (players.isEmpty()) {
                return java.util.Optional.empty();
            }
            players.sort(Comparator.comparing(player -> player.getUUID().toString()));
            ClientboundPlayerInfoUpdatePacket initializing =
                    ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(players);
            List<ClientboundPlayerInfoUpdatePacket.Entry> detachedEntries =
                    initializing.entries().stream()
                            .map(entry -> new ClientboundPlayerInfoUpdatePacket.Entry(
                                    entry.profileId(),
                                    detachProfile(entry.profile()),
                                    entry.listed(),
                                    entry.latency(),
                                    entry.gameMode(),
                                    entry.displayName(),
                                    entry.showHat(),
                                    entry.listOrder(),
                                    entry.chatSession()))
                            .toList();
            return java.util.Optional.of(new ClientboundPlayerInfoUpdatePacket(
                    initializing.actions(), detachedEntries));
        }

        @Override
        public List<BossBarSnapshot> activeBossBars(String worldKey) {
            return bossBars.apply(worldKey);
        }

        @Override
        public CompletionStage<Void> preload(
                String worldKey,
                List<ChunkCoordinate> chunks) {
            World world = world(worldKey);
            List<CompletableFuture<Chunk>> loads = chunks.stream()
                    .map(chunk -> world.getChunkAtAsync(chunk.x(), chunk.z(), true))
                    .toList();
            CompletableFuture<?>[] futures = loads.toArray(CompletableFuture[]::new);
            return CompletableFuture.allOf(futures);
        }

        @Override
        public CheckpointSnapshot snapshot(
                RecordingScope scope,
                List<ScopedChunk> chunks) {
            Map<String, Set<ChunkCoordinate>> selectedByWorld = new HashMap<>();
            for (ScopedChunk chunk : chunks) {
                selectedByWorld.computeIfAbsent(chunk.worldKey(), ignored -> new HashSet<>())
                        .add(new ChunkCoordinate(chunk.x(), chunk.z()));
            }

            List<PacketBlueprint> packets = new ArrayList<>();
            List<CheckpointSnapshot.Subject> subjects = new ArrayList<>();
            Map<String, List<Object>> blockStates = new HashMap<>();
            for (Map.Entry<String, Set<ChunkCoordinate>> entry : selectedByWorld.entrySet()) {
                String worldKey = entry.getKey();
                ServerLevel level = handle(worldKey);
                Set<ChunkCoordinate> selected = entry.getValue();
                dev.voldechse.replayframework.adapter.paper.v26_3.argus.Paper26_3SubjectStates
                        .snapshot(level, entity -> selected.contains(new ChunkCoordinate(
                                entity.chunkPosition().x(), entity.chunkPosition().z())))
                        .forEach(subject -> subjects.add(new CheckpointSnapshot.Subject(
                                subject.subject(), List.<Object>copyOf(subject.packets()))));
                addGlobalPackets(packets, level, worldKey);
                for (ChunkCoordinate coordinate : entry.getValue()) {
                    LevelChunk chunk = level.getChunkIfLoaded(coordinate.x(), coordinate.z());
                    if (chunk == null) {
                        continue;
                    }
                    blockStates.computeIfAbsent(worldKey, ignored -> new ArrayList<>()).addAll(
                            dev.voldechse.replayframework.adapter.paper.v26_3.argus.Paper26_3BlockStates.snapshot(chunk));
                    packets.add(blueprint(
                            new ClientboundLevelChunkWithLightPacket(
                                    chunk,
                                    level.getLightEngine(),
                                    new java.util.BitSet(),
                                    new java.util.BitSet()),
                            PacketCheckpointFamily.CHUNK_LIGHT,
                            worldKey,
                            "chunk:" + coordinate.x() + "," + coordinate.z()));
                    chunk.getBlockEntities().values().stream()
                            .map(net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket::create)
                            .forEach(packet -> packets.add(blueprint(
                                    packet,
                                    PacketCheckpointFamily.BLOCK_ENTITY,
                                    worldKey,
                                    "block:" + packet.getPos().getX() + ","
                                            + packet.getPos().getY() + "," + packet.getPos().getZ())));
                }
                addEntityPackets(packets, level, worldKey, entry.getValue());
            }
            playerProfiles().ifPresent(profiles -> {
                String profileWorld = selectedByWorld.isEmpty()
                        ? server.getWorlds().getFirst().getKey().toString()
                        : selectedByWorld.keySet().stream().min(String::compareTo).orElseThrow();
                packets.add(blueprint(
                        profiles,
                        PacketCheckpointFamily.GLOBAL_STATE,
                        profileWorld,
                        "players"));
            });
            return new CheckpointSnapshot(
                    java.util.Optional.empty(), packets, subjects, blockStates);
        }

        @Override
        public List<CheckpointSnapshot.Subject> onlinePlayerStates(RecordingScope scope) {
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
                String worldKey) {
            for (AmbientValue<?> value : Paper26_3AmbientValues.of(level)) {
                List<Object> current = value.current();
                for (int index = 0; index < current.size(); index++) {
                    packets.add(blueprint(
                            (Packet<?>) current.get(index), value.family(), worldKey, value.key() + ":" + index));
                }
            }
            // PlayerList owns one server-wide value; include it in every world's scoped state.
            packets.add(blueprint(
                    new ClientboundSetSimulationDistancePacket(
                            level.getServer().getPlayerList().getSimulationDistance()),
                    PacketCheckpointFamily.GLOBAL_STATE,
                    worldKey,
                    "simulation-distance"));
            for (BossBarSnapshot bossBar : activeBossBars(worldKey)) {
                packets.add(blueprint(
                        bossBarAdd(bossBar),
                        PacketCheckpointFamily.GLOBAL_STATE,
                        worldKey,
                        "bossbar:" + bossBar.id()));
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
                entityPositionSeeder.seed(
                        entity.getId(), worldKey, entity.getX(), entity.getY(), entity.getZ());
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

        private static GameProfile detachProfile(GameProfile profile) {
            if (profile == null) {
                return null;
            }
            return new GameProfile(
                    profile.id(),
                    profile.name(),
                    new PropertyMap(ImmutableMultimap.copyOf(profile.properties())));
        }

        private static ClientboundBossEventPacket bossBarAdd(BossBarSnapshot snapshot) {
            BossBar bar = snapshot.bar();
            BossEvent event = new SnapshotBossEvent(
                    snapshot.id(),
                    PaperAdventure.asVanilla(bar.name()),
                    BossEvent.BossBarColor.valueOf(bar.color().name()),
                    BossEvent.BossBarOverlay.valueOf(bar.overlay().name()));
            event.setProgress(bar.progress());
            event.setDarkenScreen(bar.hasFlag(BossBar.Flag.DARKEN_SCREEN));
            event.setPlayBossMusic(bar.hasFlag(BossBar.Flag.PLAY_BOSS_MUSIC));
            event.setCreateWorldFog(bar.hasFlag(BossBar.Flag.CREATE_WORLD_FOG));
            return ClientboundBossEventPacket.createAddPacket(event);
        }

        /** Detached value carrier used only by the native packet factory. */
        private static final class SnapshotBossEvent extends BossEvent {
            private SnapshotBossEvent(
                    UUID id,
                    Component name,
                    BossBarColor color,
                    BossBarOverlay overlay) {
                super(id, name, color, overlay);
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
}
