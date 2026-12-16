package dev.voldechse.replayframework.adapter.paper.capture;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCaptureState;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.key.Key;

/** Packet-derived world and boss-bar state of capture, keyed by connection. */
public final class CaptureStateIndex implements PacketCaptureState {

    private final Map<UUID, String> connectionWorlds = new ConcurrentHashMap<>();
    private final BossBarCaptureState bossBars = new BossBarCaptureState();

    @Override
    public Optional<String> world(UUID connectionId) {
        return connectionId == null
                ? Optional.empty()
                : Optional.ofNullable(connectionWorlds.get(connectionId));
    }

    @Override
    public void world(UUID connectionId, String world) {
        if (connectionId != null) {
            String nextWorld = java.util.Objects.requireNonNull(world, "world");
            String previousWorld = connectionWorlds.put(connectionId, nextWorld);
            if (previousWorld != null && !previousWorld.equals(nextWorld)) {
                bossBars.moveRecipient(connectionId, nextWorld);
            }
        }
    }

    @Override
    public BossBarCaptureState bossBars() {
        return bossBars;
    }

    @Override
    public CaptureContext contextForConnection(
            UUID connectionId, PacketDisposition disposition) {
        return new CaptureContext(
                disposition,
                world(connectionId).map(Key::key),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    @Override
    public void removeConnection(UUID connectionId) {
        if (connectionId == null) {
            return;
        }
        connectionWorlds.remove(connectionId);
        bossBars.removeRecipient(connectionId);
    }

    public void clear() {
        connectionWorlds.clear();
        bossBars.clear();
    }
}
