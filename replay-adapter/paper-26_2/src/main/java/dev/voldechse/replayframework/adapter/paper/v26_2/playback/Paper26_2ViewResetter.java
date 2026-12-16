package dev.voldechse.replayframework.adapter.paper.v26_2.playback;

import dev.voldechse.replayframework.adapter.PacketRegistry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.world.level.ChunkPos;

/**
 * Tracks only replay-visible state that can be removed with clientbound
 * Paper-26.2 packets. The writer is owned by the bridge and validates each
 * generated packet against the active transport registry before sending it.
 */
final class Paper26_2ViewResetter implements dev.voldechse.replayframework.adapter.paper.playback.ViewResetter {

    private final PacketRegistry registry;
    private final Consumer<Object> writer;
    private final Supplier<List<Object>> liveState;
    private final ReplayViewState state = new ReplayViewState();
    private final Map<Integer, BlockPos> blockCracks = new LinkedHashMap<>();

    Paper26_2ViewResetter(
            PacketRegistry registry,
            Consumer<Object> writer,
            Supplier<List<Object>> liveState) {
        this.liveState = Objects.requireNonNull(liveState, "liveState");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.writer = Objects.requireNonNull(writer, "writer");
    }

    /** Observes one successfully decoded and planned replay packet. Returns whether it may be sent. */
    @Override
    public boolean observe(Object packet) {
        Objects.requireNonNull(packet, "packet");
        boolean[] accept = {true};

        if (packet instanceof net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket crack) {
            if (crack.getProgress() >= 0 && crack.getProgress() < 10) {
                blockCracks.put(crack.getId(), crack.getPos());
            } else {
                blockCracks.remove(crack.getId());
            }
        }
        if (packet instanceof ClientboundAddEntityPacket addEntity) {
            state.entityIds.add(addEntity.getId());
        } else if (packet instanceof ClientboundRemoveEntitiesPacket removeEntities) {
            removeEntities.getEntityIds().forEach((int id) -> state.entityIds.remove(id));
        } else if (packet instanceof ClientboundSetEntityDataPacket entityData) {
            state.entityIds.add(entityData.id());
        } else {
            observeEntityIdByConvention(packet);
        }

        if (packet instanceof ClientboundLevelChunkWithLightPacket chunk) {
            state.chunkPositions.add(new ChunkKey(chunk.getX(), chunk.getZ()));
        } else if (packet instanceof ClientboundForgetLevelChunkPacket forget) {
            state.chunkPositions.remove(new ChunkKey(forget.pos().x(), forget.pos().z()));
        }

        if (packet instanceof ClientboundBossEventPacket bossEvent) {
            bossEvent.dispatch(new ClientboundBossEventPacket.Handler() {
                @Override
                public void add(UUID id, net.minecraft.network.chat.Component name, float progress,
                        net.minecraft.world.BossEvent.BossBarColor color,
                        net.minecraft.world.BossEvent.BossBarOverlay overlay,
                        boolean darkenSky, boolean playMusic, boolean createWorldFog) {
                    state.bossBarIds.add(id);
                }

                @Override
                public void remove(UUID id) {
                    accept[0] = state.bossBarIds.remove(id);
                }

                @Override
                public void updateProgress(UUID id, float progress) {
                    accept[0] = state.bossBarIds.contains(id);
                }

                @Override
                public void updateName(UUID id, net.minecraft.network.chat.Component name) {
                    accept[0] = state.bossBarIds.contains(id);
                }

                @Override
                public void updateStyle(UUID id,
                        net.minecraft.world.BossEvent.BossBarColor color,
                        net.minecraft.world.BossEvent.BossBarOverlay overlay) {
                    accept[0] = state.bossBarIds.contains(id);
                }

                @Override
                public void updateProperties(UUID id, boolean darkenSky, boolean playMusic,
                        boolean createWorldFog) {
                    accept[0] = state.bossBarIds.contains(id);
                }
            });
        }

        if (packet instanceof ClientboundPlayerInfoUpdatePacket update) {
            state.tabListProfileIds.addAll(update.entries().stream()
                    .map(ClientboundPlayerInfoUpdatePacket.Entry::profileId)
                    .toList());
        } else if (packet instanceof ClientboundPlayerInfoRemovePacket remove) {
            state.tabListProfileIds.removeAll(remove.profileIds());
        }
        return accept[0];
    }

    /**
     * Sends a deterministic clear sequence. State is cleared only after all
     * writes have been accepted by the bridge writer.
     */
    @Override
    public void reset() {
        List<Object> packets = new ArrayList<>();
        addBlockCrackRemovals(packets);
        addEntityRemoval(packets);
        for (ChunkKey chunk : state.chunkPositions) {
            packets.add(new ClientboundForgetLevelChunkPacket(new ChunkPos(chunk.x(), chunk.z())));
        }
        addBossBarRemovals(packets);
        addTabListRemoval(packets);

        write(packets);
    }

    /**
     * Removes what the replay added to the client when the playback ends.
     *
     * <p>Only state whose identity belongs to the replay is removed: boss
     * bars and tab-list entries carry replay UUIDs, entities and block cracks
     * replay entity IDs. They survive a world change of the viewer and would
     * otherwise stay after leaving. Chunks are left alone: their positions
     * are not replay-owned, and an integration that moves the viewer back
     * before closing would lose the live chunks at the same positions. The
     * world change the integration performs replaces them anyway.</p>
     */
    @Override
    public void detach() {
        List<Object> packets = new ArrayList<>();
        addBlockCrackRemovals(packets);
        addEntityRemoval(packets);
        addBossBarRemovals(packets);
        addTabListRemoval(packets);
        // The replay left the viewer's clocks standing and may have set its
        // simulation distance; the live server only sends either again when
        // it changes, and a world change does not.
        packets.addAll(liveState.get());
        write(packets);
    }

    private void write(List<Object> packets) {
        for (Object packet : packets) {
            writer.accept(packet);
        }
        state.clear();
        blockCracks.clear();
    }

    private void addBlockCrackRemovals(List<Object> packets) {
        blockCracks.forEach((id, pos) -> packets.add(
                new net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket(id, pos, -1)));
    }

    private void addEntityRemoval(List<Object> packets) {
        if (!state.entityIds.isEmpty()) {
            packets.add(new ClientboundRemoveEntitiesPacket(state.entityIds.stream()
                    .mapToInt(Integer::intValue)
                    .toArray()));
        }
    }

    private void addBossBarRemovals(List<Object> packets) {
        for (UUID id : state.bossBarIds) {
            packets.add(ClientboundBossEventPacket.createRemovePacket(id));
        }
    }

    private void addTabListRemoval(List<Object> packets) {
        if (!state.tabListProfileIds.isEmpty()) {
            packets.add(new ClientboundPlayerInfoRemovePacket(new ArrayList<>(state.tabListProfileIds)));
        }
    }

    private void observeEntityIdByConvention(Object packet) {
        String simpleName = packet.getClass().getSimpleName();
        if (!simpleName.contains("Entity")) {
            return;
        }
        try {
            Integer id = invokeInt(packet, "getId");
            if (id == null) {
                id = invokeInt(packet, "id");
            }
            if (id != null) {
                state.entityIds.add(id);
            }
        } catch (ReflectiveOperationException ignored) {
            // Packet families without a stable entity accessor do not create
            // a tracked removal entry; they remain replay-valid packets.
        }
    }

    private static Integer invokeInt(Object target, String methodName)
            throws ReflectiveOperationException {
        Object value = target.getClass().getMethod(methodName).invoke(target);
        return value instanceof Integer integer ? integer : null;
    }

    private final class ReplayViewState {
        private final Set<Integer> entityIds = new LinkedHashSet<>();
        private final Set<ChunkKey> chunkPositions = new LinkedHashSet<>();
        private final Set<UUID> bossBarIds = new LinkedHashSet<>();
        private final Set<UUID> tabListProfileIds = new LinkedHashSet<>();

        private void clear() {
            entityIds.clear();
            chunkPositions.clear();
            bossBarIds.clear();
            tabListProfileIds.clear();
        }
    }

    private record ChunkKey(int x, int z) {}
}
