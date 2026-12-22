package dev.voldechse.replayframework.adapter.paper.v26_2.argus.value;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.paper.argus.value.BossBarRegistry;
import dev.voldechse.replayframework.adapter.paper.argus.value.BossBarValue;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** The boss bars of a Paper 26.2 level. */
public final class Paper26_2BossBars extends BossBarValue<ServerBossEvent> {

    private final ServerLevel level;
    private final Supplier<Coverage> coverage;
    private final BossBarRegistry registry;

    public Paper26_2BossBars(ServerLevel level, Supplier<Coverage> coverage, BossBarRegistry registry) {
        this.level = Objects.requireNonNull(level, "level");
        this.coverage = Objects.requireNonNull(coverage, "coverage");
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    @Override
    protected List<ServerBossEvent> bars() {
        return registry.all(ServerBossEvent.class);
    }

    @Override
    protected Optional<Bar<ServerBossEvent>> look(ServerBossEvent bar) {
        if (!bar.isVisible() || bar.getPlayers().stream().noneMatch(this::covered)) {
            return Optional.empty();
        }
        return Optional.of(new Bar<>(
                bar,
                bar.getName(),
                bar.getProgress(),
                List.of(bar.getColor(), bar.getOverlay()),
                List.of(bar.shouldDarkenScreen(), bar.shouldPlayBossMusic(), bar.shouldCreateWorldFog())));
    }

    /** A player who has left keeps being listed by some bars. */
    private boolean covered(ServerPlayer player) {
        return !player.hasDisconnected()
                && player.level() == level
                && coverage.get().contains(
                        level.dimension().identifier().toString(), player.getX(), player.getZ());
    }

    @Override
    protected UUID id(ServerBossEvent bar) {
        return bar.getId();
    }

    @Override
    protected Object add(ServerBossEvent bar) {
        return ClientboundBossEventPacket.createAddPacket(bar);
    }

    @Override
    protected Object remove(UUID id) {
        return ClientboundBossEventPacket.createRemovePacket(id);
    }

    @Override
    protected Object progress(ServerBossEvent bar) {
        return ClientboundBossEventPacket.createUpdateProgressPacket(bar);
    }

    @Override
    protected Object name(ServerBossEvent bar) {
        return ClientboundBossEventPacket.createUpdateNamePacket(bar);
    }

    @Override
    protected Object style(ServerBossEvent bar) {
        return ClientboundBossEventPacket.createUpdateStylePacket(bar);
    }

    @Override
    protected Object flags(ServerBossEvent bar) {
        return ClientboundBossEventPacket.createUpdatePropertiesPacket(bar);
    }
}
