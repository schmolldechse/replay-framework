package dev.voldechse.replayframework.adapter.paper.v26_3;

import dev.voldechse.replayframework.adapter.paper.protocol.ProtocolSnapshot;
import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.AbstractReplayAdapter;
import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.PlaybackBridge;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import java.util.Optional;
import java.util.function.Function;
import org.bukkit.entity.Player;

/**
 * Paper 26.3 adapter composition root for the version-neutral replay ports.
 *
 * <p>This class verifies adapter compatibility before publication. It does not
 * install a network handler, prepare a world, manage a player state or implement
 * capture, checkpoint or playback behavior; those responsibilities are supplied
 * by the surrounding runtime composition.</p>
 */
public final class Paper26_3ReplayAdapter extends AbstractReplayAdapter {

    private final Optional<PacketInspector> packetInspector;

    private static final String ADAPTER_ID = "paper-26.3";
    private static final String MINECRAFT_VERSION = "26.3";
    /** Raised when a change would make older replays of this adapter play wrongly. */
    private static final int PAYLOAD_VERSION = 1;

    /**
     * Creates a verified adapter with its runtime ports injected.
     *
     * @param captureBridge capture port supplied by the runtime composition
     * @param checkpointEncoder checkpoint port supplied by the runtime composition
     * @param playbackFactory playback factory supplied by the runtime composition
     * @throws IncompatibleAdapterException when the live Paper registry is not 26.3
     * @throws NullPointerException when an adapter port is absent
     */
    public Paper26_3ReplayAdapter(
            CaptureBridge captureBridge,
            CheckpointEncoder checkpointEncoder,
            Function<Player, PlaybackBridge> playbackFactory) {
        this(discover(), captureBridge, checkpointEncoder, playbackFactory, Optional.empty());
    }

    /**
     * Creates a verified adapter that also decodes stored packets.
     *
     * @param captureBridge capture port supplied by the runtime composition
     * @param checkpointEncoder checkpoint port supplied by the runtime composition
     * @param playbackFactory playback factory supplied by the runtime composition
     * @param packetInspector decoder for packet inspection
     * @throws IncompatibleAdapterException when the live Paper registry does not fit
     */
    public Paper26_3ReplayAdapter(
            CaptureBridge captureBridge,
            CheckpointEncoder checkpointEncoder,
            Function<Player, PlaybackBridge> playbackFactory,
            PacketInspector packetInspector) {
        this(discover(), captureBridge, checkpointEncoder, playbackFactory, Optional.of(packetInspector));
    }

    private Paper26_3ReplayAdapter(
            Components components,
            CaptureBridge captureBridge,
            CheckpointEncoder checkpointEncoder,
            Function<Player, PlaybackBridge> playbackFactory,
            Optional<PacketInspector> packetInspector) {
        super(components.descriptor(), components.registry(), captureBridge,
                checkpointEncoder, playbackFactory);
        this.packetInspector = packetInspector;
    }

    @Override
    public Optional<PacketInspector> packetInspector() {
        return packetInspector;
    }

    @Override
    public dev.voldechse.replayframework.adapter.SceneObservation sceneObservation() {
        return captureBridge() instanceof
                        dev.voldechse.replayframework.adapter.paper.capture.PaperCaptureBridge bridge
                ? bridge.sceneObservation()
                : dev.voldechse.replayframework.adapter.SceneObservation.none();
    }

    private static Components discover() {
        ProtocolSnapshot snapshot =
                new Paper26_3ProtocolIntrospector().inspect();
        if (!MINECRAFT_VERSION.equals(snapshot.minecraftVersion())) {
            throw new IncompatibleAdapterException(
                    "unsupported Paper Minecraft version " + snapshot.minecraftVersion());
        }
        PacketRegistry registry = Paper26_3PacketRegistry.fromSnapshot(snapshot);
        return new Components(new AdapterDescriptor(ADAPTER_ID, snapshot.protocolVersion(),
                PAYLOAD_VERSION, registry.fingerprint()), registry);
    }

    private record Components(AdapterDescriptor descriptor, PacketRegistry registry) {}

}
