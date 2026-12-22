package dev.voldechse.replayframework.adapter.paper.nms;

import dev.voldechse.replayframework.adapter.AbstractReplayAdapter;
import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.capture.CaptureBridge;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.capture.PaperCaptureBridge;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsProtocolIntrospector;
import dev.voldechse.replayframework.adapter.paper.nms.version.AdapterVersion;
import dev.voldechse.replayframework.adapter.paper.protocol.ProtocolSnapshot;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.adapter.provider.TestedRelease;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.bukkit.entity.Player;

/**
 * Paper adapter composition root for the version-neutral replay ports.
 *
 * <p>This class verifies adapter compatibility before publication. It does not
 * install a network handler, prepare a world, manage a player state or implement
 * capture, checkpoint or playback behavior; those responsibilities are supplied
 * by the surrounding runtime composition.</p>
 */
public final class NmsReplayAdapter extends AbstractReplayAdapter {

    private final Optional<PacketInspector> packetInspector;

    /**
     * Creates a verified adapter with its runtime ports injected.
     *
     * @param version what the version module brings
     * @param captureBridge capture port supplied by the runtime composition
     * @param checkpointEncoder checkpoint port supplied by the runtime composition
     * @param playbackFactory playback factory supplied by the runtime composition
     * @throws IncompatibleAdapterException when the server has other packets than the adapter defines
     * @throws NullPointerException when an adapter port is absent
     */
    public NmsReplayAdapter(
            AdapterVersion version,
            CaptureBridge captureBridge,
            CheckpointEncoder checkpointEncoder,
            Function<Player, PlaybackBridge> playbackFactory) {
        this(discover(version), captureBridge, checkpointEncoder, playbackFactory, Optional.empty());
    }

    /**
     * Creates a verified adapter that also decodes stored packets.
     *
     * @param version what the version module brings
     * @param captureBridge capture port supplied by the runtime composition
     * @param checkpointEncoder checkpoint port supplied by the runtime composition
     * @param playbackFactory playback factory supplied by the runtime composition
     * @param packetInspector decoder for packet inspection
     * @throws IncompatibleAdapterException when the server has other packets than the adapter defines
     */
    public NmsReplayAdapter(
            AdapterVersion version,
            CaptureBridge captureBridge,
            CheckpointEncoder checkpointEncoder,
            Function<Player, PlaybackBridge> playbackFactory,
            PacketInspector packetInspector) {
        this(discover(version), captureBridge, checkpointEncoder, playbackFactory, Optional.of(packetInspector));
    }

    private NmsReplayAdapter(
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
    public SceneObservation sceneObservation() {
        return ((PaperCaptureBridge) captureBridge())
                .sceneObservation();
    }

    private static Components discover(AdapterVersion version) {
        ProtocolSnapshot snapshot = new NmsProtocolIntrospector(version.adapterId()).inspect();
        PacketRegistry registry = NmsPacketRegistry.fromSnapshot(version, snapshot);
        return new Components(new AdapterDescriptor(
                version.adapterId(),
                snapshot.protocolVersion(),
                version.payloadVersion(),
                registry.fingerprint(),
                version.payloadVersion(),
                version.testedReleases().stream()
                        .map(TestedRelease::protocolVersion)
                        .collect(Collectors.toUnmodifiableSet())), registry);
    }

    private record Components(AdapterDescriptor descriptor, PacketRegistry registry) {}

}
