package dev.voldechse.replayframework.adapter.paper.v26_2.playback;

import dev.voldechse.replayframework.adapter.PacketRegistry;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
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
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.scores.DisplaySlot;

/**
 * Tracks only replay-visible state that can be removed with clientbound
 * Paper-26.2 packets. The writer is owned by the bridge and validates each
 * generated packet against the active transport registry before sending it.
 */
final class Paper26_2ViewResetter implements dev.voldechse.replayframework.adapter.paper.playback.ViewResetter {

    private final PacketRegistry registry;
    private final Consumer<Object> writer;
    private final Consumer<Throwable> failureHandler;
    private final Supplier<List<Object>> liveState;
    private final ReplayViewState state = new ReplayViewState();
    private final Map<Integer, BlockPos> blockCracks = new LinkedHashMap<>();

    Paper26_2ViewResetter(
            PacketRegistry registry,
            Consumer<Object> writer,
            Consumer<Throwable> failureHandler,
            Supplier<List<Object>> liveState) {
        this.liveState = Objects.requireNonNull(liveState, "liveState");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.writer = Objects.requireNonNull(writer, "writer");
        this.failureHandler = Objects.requireNonNull(failureHandler, "failureHandler");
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

        if (packet instanceof ClientboundOpenScreenPacket openScreen) {
            state.containerId = openScreen.getContainerId();
        } else if (packet instanceof ClientboundContainerClosePacket close) {
            state.containerId = state.containerId != null && state.containerId == close.getContainerId()
                    ? null
                    : state.containerId;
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
            if (team.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.ADD) {
                state.teamNames.add(team.getName());
            } else if (team.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.REMOVE) {
                state.teamNames.remove(team.getName());
            }
        }

        if (packet instanceof ClientboundSetObjectivePacket objective) {
            if (objective.getMethod() == ClientboundSetObjectivePacket.METHOD_REMOVE) {
                state.objectiveNames.remove(objective.getObjectiveName());
            } else {
                state.objectiveNames.add(objective.getObjectiveName());
            }
        } else if (packet instanceof ClientboundSetDisplayObjectivePacket display) {
            if (display.getObjectiveName() == null) {
                state.displaySlots.remove(display.getSlot());
            } else {
                state.displaySlots.add(display.getSlot());
            }
        } else if (packet instanceof ClientboundSetScorePacket score) {
            state.scores.put(new ScoreKey(score.owner(), score.objectiveName()), Boolean.TRUE);
        } else if (packet instanceof ClientboundResetScorePacket score) {
            state.scores.remove(new ScoreKey(score.owner(), score.objectiveName()));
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
        if (state.containerId != null) {
            packets.add(new ClientboundContainerClosePacket(state.containerId));
        }
        addBossBarRemovals(packets);
        for (String teamName : state.teamNames) {
            packets.add(teamRemoval(teamName));
        }
        for (DisplaySlot slot : state.displaySlots) {
            packets.add(new ClientboundSetDisplayObjectivePacket(slot, null));
        }
        for (String objectiveName : state.objectiveNames) {
            packets.add(objectiveRemoval(objectiveName));
        }
        for (ScoreKey score : state.scores.keySet()) {
            packets.add(new ClientboundResetScorePacket(score.owner(), score.objectiveName()));
        }
        addTabListRemoval(packets);

        try {
            write(packets);
        } catch (Throwable failure) {
            reportFailure(failure);
            throw failure;
        }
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

    private static ClientboundSetPlayerTeamPacket teamRemoval(String name) {
        return decodePacket(
                buffer -> {
                    buffer.writeUtf(name);
                    buffer.writeByte(1);
                },
                ClientboundSetPlayerTeamPacket.STREAM_CODEC);
    }

    private static ClientboundSetObjectivePacket objectiveRemoval(String name) {
        return decodePacket(
                buffer -> {
                    buffer.writeUtf(name);
                    buffer.writeByte(ClientboundSetObjectivePacket.METHOD_REMOVE);
                },
                ClientboundSetObjectivePacket.STREAM_CODEC);
    }

    private static <T> T decodePacket(
            Consumer<RegistryFriendlyByteBuf> encoder,
            net.minecraft.network.codec.StreamCodec<RegistryFriendlyByteBuf, T> codec) {
        ByteBuf source = Unpooled.buffer();
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(source, RegistryAccess.EMPTY);
        try {
            encoder.accept(buffer);
            return codec.decode(buffer);
        } finally {
            source.release();
        }
    }

    private void reportFailure(Throwable failure) {
        try {
            failureHandler.accept(Objects.requireNonNull(failure, "failure"));
        } catch (Throwable ignored) {
            // Reset failure reporting must not escape the event loop.
        }
    }

    private final class ReplayViewState {
        private final Set<Integer> entityIds = new LinkedHashSet<>();
        private final Set<ChunkKey> chunkPositions = new LinkedHashSet<>();
        private final Set<UUID> bossBarIds = new LinkedHashSet<>();
        private final Set<String> teamNames = new LinkedHashSet<>();
        private final Set<String> objectiveNames = new LinkedHashSet<>();
        private final Set<DisplaySlot> displaySlots = new LinkedHashSet<>();
        private final Set<UUID> tabListProfileIds = new LinkedHashSet<>();
        private final LinkedHashMap<ScoreKey, Boolean> scores = new LinkedHashMap<>();
        private Integer containerId;

        private void clear() {
            entityIds.clear();
            chunkPositions.clear();
            bossBarIds.clear();
            teamNames.clear();
            objectiveNames.clear();
            displaySlots.clear();
            tabListProfileIds.clear();
            scores.clear();
            containerId = null;
        }
    }

    private record ChunkKey(int x, int z) {}

    private record ScoreKey(String owner, String objectiveName) {
        private ScoreKey {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(objectiveName, "objectiveName");
        }
    }
}
