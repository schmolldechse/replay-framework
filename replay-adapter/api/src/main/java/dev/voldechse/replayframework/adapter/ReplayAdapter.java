package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.adapter.capture.CaptureBridge;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.content.RecordedContent;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import java.util.Objects;
import java.util.Optional;
import org.bukkit.entity.Player;

/**
 * Complete adapter contract consumed by core and runtime composition.
 *
 * <p>The Paper {@link Player} is accepted only at the prepared playback
 * boundary. No NMS, Netty or player-state type is exposed by this contract.</p>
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
     * Returns what understands the content of recorded frames.
     *
     * @return the adapter's one reader of recorded content
     */
    RecordedContent recordedContent();

    /**
     * Returns the decoder for packet inspection. Adapters that cannot decode
     * stored packets keep the default.
     *
     * @return the decoder, or empty
     */
    default Optional<PacketInspector> packetInspector() {
        return Optional.empty();
    }

    /**
     * Opens a bridge for one prepared viewer.
     *
     * @param player Paper viewer at the integration boundary
     * @return open playback bridge
     * @throws IncompatibleAdapterException when the adapter was not verified
     */
    PlaybackBridge openPlayback(Player player);

    /** Opens and binds a bridge to the isolated playback identity context. */
    default PlaybackBridge openPlayback(
            Player player,
            PlaybackIdentityContext identityContext) {
        PlaybackBridge bridge = Objects.requireNonNull(openPlayback(player), "openPlayback result");
        bridge.setIdentityContext(Objects.requireNonNull(identityContext, "identityContext"));
        return bridge;
    }

    /**
     * Verifies that the adapter descriptor and immutable registry agree before
     * capture or playback is installed.
     *
     * @throws NullPointerException when a required adapter port is absent
     * @throws IncompatibleAdapterException when fingerprints differ
     */
    default void verifyDescriptorAndRegistry() {
        AdapterDescriptor adapterDescriptor = Objects.requireNonNull(descriptor(), "descriptor");
        PacketRegistry registry = Objects.requireNonNull(packetRegistry(), "packetRegistry");
        Objects.requireNonNull(captureBridge(), "captureBridge");
        Objects.requireNonNull(checkpointEncoder(), "checkpointEncoder");
        Objects.requireNonNull(recordedContent(), "recordedContent");
        String registryFingerprint = Objects.requireNonNull(
                registry.fingerprint(), "registry.fingerprint");
        if (!adapterDescriptor.registryFingerprint().equals(registryFingerprint)) {
            throw new IncompatibleAdapterException(
                    "adapter descriptor fingerprint " + adapterDescriptor.registryFingerprint()
                            + " differs from registry fingerprint " + registryFingerprint);
        }
    }
}
