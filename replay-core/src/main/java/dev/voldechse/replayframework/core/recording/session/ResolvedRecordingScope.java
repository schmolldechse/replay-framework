package dev.voldechse.replayframework.core.recording.session;

import dev.voldechse.replayframework.adapter.capture.CaptureEvent;
import dev.voldechse.replayframework.adapter.capture.CapturedPacket;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.api.recording.CapturePolicy;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.key.Key;

/**
 * Immutable recording-scope configuration.
 *
 * <p>Paper and chunk resolution happen before this object is handed to a
 * capture sink. The sink only reads the already-resolved policy
 * values, so it never performs world access, chunk loading or I/O on a Netty
 * event loop.</p>
 */
public final class ResolvedRecordingScope {
    private final RecordingScope requested;
    private final Set<Key> worlds;
    private final List<CuboidRegion> regions;
    private final CapturePolicy capturePolicy;
    private final Set<UUID> participants;

    public ResolvedRecordingScope(
            RecordingScope requested,
            Set<Key> worlds,
            List<CuboidRegion> regions,
            CapturePolicy capturePolicy,
            Set<UUID> participants) {
        this.requested = Objects.requireNonNull(requested, "requested");
        this.worlds = Set.copyOf(Objects.requireNonNull(worlds, "worlds"));
        this.regions = List.copyOf(Objects.requireNonNull(regions, "regions"));
        this.capturePolicy = Objects.requireNonNull(capturePolicy, "capturePolicy");
        this.participants = Set.copyOf(Objects.requireNonNull(participants, "participants"));
    }

    RecordingScope requested() {
        return requested;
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
    boolean accepts(CaptureEvent packet) {
        Objects.requireNonNull(packet, "packet");
        return !isExcluded(packet.disposition()) && acceptsChat(packet);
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

    /**
     * Titles, action bars and other configurable packets are not chat and
     * remain eligible unless their whole category is excluded.
     */
    private boolean acceptsChat(CaptureEvent event) {
        return !(event instanceof CapturedPacket packet)
                || packet.disposition() != PacketDisposition.CONFIGURABLE
                || packet.chat().isEmpty()
                || (capturePolicy.includeChat() && capturePolicy.chatFilter().test(packet.chat().orElseThrow()));
    }
}
