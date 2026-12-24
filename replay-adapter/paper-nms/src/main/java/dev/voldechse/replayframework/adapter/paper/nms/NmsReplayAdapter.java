package dev.voldechse.replayframework.adapter.paper.nms;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.capture.CaptureBridge;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.capture.PaperCaptureBridge;
import dev.voldechse.replayframework.adapter.paper.nms.replay.NmsReplayPackets;
import dev.voldechse.replayframework.adapter.replay.ReplayPackets;
import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * The Paper adapter with its description, its recording and its reading of replays.
 *
 * <p>It does not install a network handler, prepare a world or manage a player
 * state. The surrounding runtime does that.</p>
 */
public final class NmsReplayAdapter implements ReplayAdapter {

    private final AdapterDescriptor descriptor;
    private final PaperCaptureBridge captureBridge;
    private final CheckpointEncoder checkpointEncoder;
    private final NmsReplayPackets.Server server;

    /**
     * @param descriptor identity of the adapter on this server
     * @param captureBridge records packets
     * @param checkpointEncoder records checkpoints
     * @param server what the replays of the server share
     */
    public NmsReplayAdapter(
            AdapterDescriptor descriptor,
            PaperCaptureBridge captureBridge,
            CheckpointEncoder checkpointEncoder,
            NmsReplayPackets.Server server) {
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        this.captureBridge = Objects.requireNonNull(captureBridge, "captureBridge");
        this.checkpointEncoder = Objects.requireNonNull(checkpointEncoder, "checkpointEncoder");
        this.server = Objects.requireNonNull(server, "server");
    }

    @Override
    public AdapterDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public PacketRegistry packetRegistry() {
        return server.packets();
    }

    @Override
    public CaptureBridge captureBridge() {
        return captureBridge;
    }

    @Override
    public CheckpointEncoder checkpointEncoder() {
        return checkpointEncoder;
    }

    @Override
    public SceneObservation sceneObservation() {
        return captureBridge.sceneObservation();
    }

    @Override
    public ReplayPackets read(PayloadNumbers numbers, Consumer<MissingEntry> missing) {
        return new NmsReplayPackets(server, numbers, missing);
    }
}
