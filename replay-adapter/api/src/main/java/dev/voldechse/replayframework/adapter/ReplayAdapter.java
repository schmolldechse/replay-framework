package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.adapter.capture.CaptureBridge;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.replay.ReplayPackets;
import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import java.util.function.Consumer;

/**
 * Complete adapter contract consumed by core and runtime composition.
 *
 * <p>No NMS, Netty or player-state type is exposed by this contract.</p>
 */
public interface ReplayAdapter {

    /**
     * Returns the immutable adapter compatibility descriptor.
     *
     * @return adapter descriptor
     */
    AdapterDescriptor descriptor();

    /**
     * Returns the immutable packet registry for this adapter instance.
     *
     * @return packet registry
     */
    PacketRegistry packetRegistry();

    /**
     * Returns the adapter-owned capture bridge.
     *
     * @return capture bridge
     */
    CaptureBridge captureBridge();

    /**
     * Returns the adapter-owned checkpoint encoder.
     *
     * @return checkpoint encoder
     */
    CheckpointEncoder checkpointEncoder();

    /**
     * Returns the adapter's virtual-observer source.
     */
    SceneObservation sceneObservation();

    /**
     * Opens the packets of one replay this adapter can play. It may be called
     * from any thread.
     *
     * @param numbers what the numbers in the packets mean, as the replay's manifest says
     * @param missing receives each entry the packets refer to and this server
     *                lacks, once, on the thread that read the packet
     */
    ReplayPackets read(PayloadNumbers numbers, Consumer<MissingEntry> missing);
}
