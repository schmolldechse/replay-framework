package dev.voldechse.replayframework.core.replay;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.core.artifact.ReplayStores;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The one place that decides whether a replay can be played with the active
 * adapter. See {@code docs/format-versioning.md}.
 *
 * <p>{@link #of(ReplayManifest, AdapterDescriptor)} is the complete check.
 * {@link #ofCatalog} uses only what the catalog stores and what the stores
 * said about themselves, for listings without fetching the manifest; it cannot
 * see the numbers of the packets, which the complete check adds when the replay
 * is opened. Required features are not checked here: reading a manifest with an
 * unknown one already fails.</p>
 */
public final class CompatibilityCheck {

    private static final ReplayCompatibility PLAYABLE = new ReplayCompatibility.Playable();

    private CompatibilityCheck() {
    }

    /**
     * Checks a replay by its manifest.
     *
     * @param manifest the replay's manifest
     * @param adapter the active adapter
     * @return the result
     */
    public static ReplayCompatibility of(ReplayManifest manifest, AdapterDescriptor adapter) {
        Objects.requireNonNull(manifest, "manifest");
        ReplayCompatibility identity = of(Identity.of(manifest), adapter);
        if (!identity.playable()) {
            return identity;
        }
        return samePackets(manifest.numbers().packets(), adapter.numbers().packets());
    }

    /** Other registries may differ: the adapter reads a replay with the numbers it was recorded with. */
    private static ReplayCompatibility samePackets(List<String> recorded, List<String> here) {
        for (int id = 0; id < Math.max(recorded.size(), here.size()); id++) {
            String before = id < recorded.size() ? recorded.get(id) : "none";
            String now = id < here.size() ? here.get(id) : "none";
            if (!before.equals(now)) {
                return new ReplayCompatibility.AdapterMismatch(
                        "packet " + id + " is " + now + " here and was " + before + " when the replay was recorded");
            }
        }
        return PLAYABLE;
    }

    /**
     * Checks a replay by its catalog row.
     *
     * @param replay the catalog row
     * @param stores where the stores are that the listed replays lie in
     * @param adapter the active adapter
     * @return the result; the numbers of the packets are not checked
     */
    public static ReplayCompatibility ofCatalog(
            ReplayRepository.ReplayRow replay,
            Map<StoreId, ReplayStores.Whereabouts> stores,
            AdapterDescriptor adapter) {
        Objects.requireNonNull(replay, "replay");
        if (replay.store().isEmpty()) {
            return of(Identity.of(replay), adapter);
        }
        String store = replay.store().get().toString();
        return switch (stores.get(replay.store().get())) {
            case HERE -> of(Identity.of(replay), adapter);
            case UNREACHABLE -> new ReplayCompatibility.StoreUnreachable(store);
            case MISSING -> new ReplayCompatibility.StoreMissing(store);
        };
    }

    private static ReplayCompatibility of(Identity replay, AdapterDescriptor adapter) {
        Objects.requireNonNull(adapter, "adapter");
        ReplayFormatVersions.Artifact manifest = ReplayFormatVersions.Artifact.MANIFEST;
        if (!manifest.readable(replay.formatVersion())) {
            return new ReplayCompatibility.UnsupportedFormat(replay.formatVersion(), manifest.current());
        }
        if (!adapter.adapterId().equals(replay.adapterId())) {
            return new ReplayCompatibility.AdapterMissing(replay.adapterId(), replay.protocolVersion());
        }
        if (!adapter.playsProtocol(replay.protocolVersion())) {
            return new ReplayCompatibility.ProtocolUntested(replay.protocolVersion(), adapter.protocolVersion());
        }
        if (!adapter.playsPayload(replay.payloadVersion())) {
            return new ReplayCompatibility.AdapterMismatch("the adapter plays payload versions "
                    + adapter.oldestPlayablePayloadVersion() + " to " + adapter.payloadVersion()
                    + ", the replay has " + replay.payloadVersion());
        }
        return PLAYABLE;
    }

    /**
     * What identifies the format and the adapter of a replay.
     *
     * @param formatVersion container format version
     * @param adapterId adapter the replay was recorded with
     * @param protocolVersion Minecraft protocol version
     * @param payloadVersion adapter payload version
     */
    private record Identity(int formatVersion, String adapterId, int protocolVersion, int payloadVersion) {
        /** Validates the adapter identifier. */
        private Identity {
            Objects.requireNonNull(adapterId, "adapterId");
        }

        private static Identity of(ReplayRepository.ReplayRow replay) {
            return new Identity(replay.formatVersion(), replay.adapterId(),
                    replay.protocolVersion(), replay.payloadVersion());
        }

        private static Identity of(ReplayManifest manifest) {
            return new Identity(manifest.format(), manifest.adapterId(),
                    manifest.protocolVersion(), manifest.payloadVersion());
        }
    }
}
