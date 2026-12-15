package dev.voldechse.replayframework.adapter.paper.capture;

import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;

/** One complete boss-bar state detached for a checkpoint. */
public record BossBarSnapshot(UUID id, BossBar bar) {

    public BossBarSnapshot {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(bar, "bar");
    }
}
