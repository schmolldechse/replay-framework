package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.adapter.capture.CaptureBridge;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.content.RecordedContent;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import java.util.Objects;
import java.util.function.Function;
import org.bukkit.entity.Player;

/** Shared, NMS-free composition for one verified replay adapter. */
public abstract class AbstractReplayAdapter implements ReplayAdapter {

    private final AdapterDescriptor descriptor;
    private final PacketRegistry packetRegistry;
    private final CaptureBridge captureBridge;
    private final CheckpointEncoder checkpointEncoder;
    private final RecordedContent recordedContent;
    private final Function<Player, PlaybackBridge> playbackFactory;

    protected AbstractReplayAdapter(
            AdapterDescriptor descriptor,
            PacketRegistry packetRegistry,
            CaptureBridge captureBridge,
            CheckpointEncoder checkpointEncoder,
            RecordedContent recordedContent,
            Function<Player, PlaybackBridge> playbackFactory) {
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        this.packetRegistry = Objects.requireNonNull(packetRegistry, "packetRegistry");
        this.captureBridge = Objects.requireNonNull(captureBridge, "captureBridge");
        this.checkpointEncoder = Objects.requireNonNull(checkpointEncoder, "checkpointEncoder");
        this.recordedContent = Objects.requireNonNull(recordedContent, "recordedContent");
        this.playbackFactory = Objects.requireNonNull(playbackFactory, "playbackFactory");
        verifyDescriptorAndRegistry();
    }

    @Override
    public final AdapterDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public final PacketRegistry packetRegistry() {
        return packetRegistry;
    }

    @Override
    public final CaptureBridge captureBridge() {
        return captureBridge;
    }

    @Override
    public final CheckpointEncoder checkpointEncoder() {
        return checkpointEncoder;
    }

    @Override
    public final RecordedContent recordedContent() {
        return recordedContent;
    }

    @Override
    public final PlaybackBridge openPlayback(Player player) {
        Objects.requireNonNull(player, "player");
        verifyDescriptorAndRegistry();
        return Objects.requireNonNull(playbackFactory.apply(player), "playbackFactory returned null");
    }
}
