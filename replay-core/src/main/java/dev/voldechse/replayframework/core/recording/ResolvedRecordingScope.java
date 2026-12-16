package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.api.recording.CapturePolicy;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.kyori.adventure.key.Key;

/**
 * Immutable recording-scope configuration.
 *
 * <p>Paper and chunk resolution happen before this object is handed to a
 * capture sink. The sink only reads the already-resolved policy
 * values, so it never performs world access, chunk loading or I/O on a Netty
 * event loop.</p>
 */
final class ResolvedRecordingScope {
    private final RecordingScope requested;
    private final long initialServerTick;
    private final Set<Key> worlds;
    private final List<CuboidRegion> regions;
    private final CapturePolicy capturePolicy;
    private final Set<UUID> participants;

    ResolvedRecordingScope(
            RecordingScope requested,
            long initialServerTick,
            Set<Key> worlds,
            List<CuboidRegion> regions,
            CapturePolicy capturePolicy,
            Set<UUID> participants) {
        this.requested = Objects.requireNonNull(requested, "requested");
        if (initialServerTick < 0L) {
            throw new IllegalArgumentException("initialServerTick must not be negative");
        }
        this.initialServerTick = initialServerTick;
        this.worlds = Set.copyOf(Objects.requireNonNull(worlds, "worlds"));
        this.regions = List.copyOf(Objects.requireNonNull(regions, "regions"));
        this.capturePolicy = Objects.requireNonNull(capturePolicy, "capturePolicy");
        this.participants = Set.copyOf(Objects.requireNonNull(participants, "participants"));
    }

    RecordingScope requested() {
        return requested;
    }

    long initialServerTick() {
        return initialServerTick;
    }

    Set<Key> worlds() {
        return worlds;
    }

    List<CuboidRegion> regions() {
        return regions;
    }

    CapturePolicy capturePolicy() {
        return capturePolicy;
    }

    /** Participants are informational selection state, not a recipient filter. */
    Set<UUID> participants() {
        return participants;
    }

    /** Returns the same resolved boundary with the request-specific policy applied. */
    ResolvedRecordingScope withCapturePolicy(CapturePolicy nextPolicy) {
        return new ResolvedRecordingScope(
                requested,
                initialServerTick,
                worlds,
                regions,
                Objects.requireNonNull(nextPolicy, "nextPolicy"),
                participants);
    }

    /**
     * Applies the capture policy without any external calls. What belongs to
     * the scope was decided by the watch that delivered the packet. Connection-control
     * and unsupported packets never become recording data; replayable packets
     * are filtered by the configured category policy.
     */
    boolean accepts(CaptureBridge.CapturePacket packet) {
        Objects.requireNonNull(packet, "packet");
        CaptureContext context = packet.context();
        PacketDisposition disposition = context.disposition().orElse(null);
        if (disposition == null) {
            return false;
        }
        if (isExcluded(disposition)) {
            return false;
        }
        if (!acceptsConfigurable(context, disposition)) {
            return false;
        }
        return true;
    }

    private boolean isExcluded(PacketDisposition disposition) {
        return switch (disposition) {
            case STATEFUL -> capturePolicy.excludedPacketCategories()
                    .contains(CapturePolicy.PacketCategory.STATEFUL);
            case EPHEMERAL -> capturePolicy.excludedPacketCategories()
                    .contains(CapturePolicy.PacketCategory.EPHEMERAL);
            case CONFIGURABLE -> capturePolicy.excludedPacketCategories()
                    .contains(CapturePolicy.PacketCategory.CONFIGURABLE);
            case CONTROL, UNSUPPORTED -> true;
        };
    }

    private boolean acceptsConfigurable(CaptureContext context, PacketDisposition disposition) {
        if (disposition != PacketDisposition.CONFIGURABLE) {
            return true;
        }
        if (context.normalizedChat().isPresent()) {
            return capturePolicy.includeChat()
                    && capturePolicy.chatFilter().test(context.normalizedChat().orElseThrow());
        }
        if (context.customPayloadChannel().isPresent()) {
            return capturePolicy.allowedCustomPayloadKeys()
                    .contains(context.customPayloadChannel().orElseThrow());
        }
        // Titles, action bars and other explicitly classified configurable
        // packets are not chat or custom payloads and remain eligible unless
        // the whole CONFIGURABLE category was excluded above.
        return true;
    }
}
