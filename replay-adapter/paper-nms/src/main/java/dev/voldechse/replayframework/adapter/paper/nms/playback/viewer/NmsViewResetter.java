package dev.voldechse.replayframework.adapter.paper.nms.playback.viewer;

import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.version.MinecraftAccess;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewResetter;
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
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/**
 * Tracks only replay-visible state that can be removed with clientbound
 * native packets. The writer is owned by the bridge and validates each
 * generated packet against the active transport registry before sending it.
 */
public final class NmsViewResetter implements ViewResetter {

    private final PacketRegistry registry;
    private final Consumer<Object> writer;
    private final Supplier<List<Object>> liveState;
    private final MinecraftAccess minecraft;
    private final ReplayViewState state = new ReplayViewState();
    private final Map<Integer, BlockPos> blockCracks = new LinkedHashMap<>();

    public NmsViewResetter(
            PacketRegistry registry,
            Consumer<Object> writer,
            Supplier<List<Object>> liveState,
            MinecraftAccess minecraft) {
        this.minecraft = Objects.requireNonNull(minecraft, "minecraft");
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
            minecraft.entityIds(removeEntities).forEach((int id) -> state.entityIds.remove(id));
        } else if (packet instanceof ClientboundSetEntityDataPacket entityData) {
            state.entityIds.add(entityData.id());
        } else {
            observeEntityIdByConvention(packet);
        }

        if (packet instanceof ClientboundLevelChunkWithLightPacket chunk) {
            state.chunkPositions.add(new ChunkKey(minecraft.chunkX(chunk), minecraft.chunkZ(chunk)));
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

        if (packet instanceof ClientboundSetPlayerTeamPacket team) {
            // A client fails on a second team of a name and on an unknown one.
            if (team.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.ADD) {
                accept[0] = state.teams.add(team.getName());
            } else if (team.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.REMOVE) {
                accept[0] = state.teams.remove(team.getName());
            } else {
                accept[0] = state.teams.contains(team.getName());
            }
        } else if (packet instanceof ClientboundSetObjectivePacket objective) {
            if (objective.getMethod() == 0) {
                accept[0] = state.objectives.add(objective.getObjectiveName());
            } else if (objective.getMethod() == 1) {
                accept[0] = state.objectives.remove(objective.getObjectiveName());
            } else {
                accept[0] = state.objectives.contains(objective.getObjectiveName());
            }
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
        addScoreboardRemovals(packets);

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
        addScoreboardRemovals(packets);
        // The replay set the viewer's ticking, left its clocks counting at the
        // replay's pace and may have set its simulation distance; the live
        // server only sends these again when they change, and a world change
        // does not.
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

    private void addScoreboardRemovals(List<Object> packets) {
        Scoreboard board = new Scoreboard();
        state.teams.forEach(name -> packets.add(
                ClientboundSetPlayerTeamPacket.createRemovePacket(board.addPlayerTeam(name))));
        state.objectives.forEach(name -> packets.add(new ClientboundSetObjectivePacket(
                board.addObjective(
                        name,
                        ObjectiveCriteria.DUMMY,
                        net.minecraft.network.chat.Component.empty(),
                        ObjectiveCriteria.RenderType.INTEGER,
                        false,
                        null),
                1)));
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
        private final Set<String> teams = new LinkedHashSet<>();
        private final Set<String> objectives = new LinkedHashSet<>();

        private void clear() {
            entityIds.clear();
            chunkPositions.clear();
            bossBarIds.clear();
            tabListProfileIds.clear();
            teams.clear();
            objectives.clear();
        }
    }

    private record ChunkKey(int x, int z) {}
}
