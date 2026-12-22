package dev.voldechse.replayframework.core.replay;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The one place that decides whether a replay can be played with the active
 * adapter. See {@code docs/format-versioning.md}.
 *
 * <p>{@link #of(ReplayManifest, AdapterDescriptor)} is the complete check.
 * {@link #ofCatalog} uses only what the catalog stores and what the stores
 * said about themselves, for listings without fetching the manifest; it cannot
 * see the registry fingerprint, which the complete check adds when the replay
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
        if (!adapter.registryFingerprint().equals(manifest.registryFingerprint())) {
            return new ReplayCompatibility.AdapterMismatch(
                    "the packet registry differs from the one the replay was recorded with");
        }
        return PLAYABLE;
    }

    /**
     * Checks a replay by its catalog row.
     *
     * @param replay the catalog row
     * @param missingStores the stores this server does not have
     * @param adapter the active adapter
     * @return the result; the registry fingerprint is not checked
     */
    public static ReplayCompatibility ofCatalog(
            ReplayRepository.ReplayRow replay, Set<StoreId> missingStores, AdapterDescriptor adapter) {
        Objects.requireNonNull(replay, "replay");
        Optional<StoreId> missing = replay.store().filter(missingStores::contains);
        return missing.isPresent()
                ? new ReplayCompatibility.StoreMissing(missing.get().toString())
                : of(Identity.of(replay), adapter);
    }

    private static ReplayCompatibility of(Identity replay, AdapterDescriptor adapter) {
        Objects.requireNonNull(adapter, "adapter");
        ReplayFormatVersions.Artifact manifest = ReplayFormatVersions.Artifact.MANIFEST;
        if (!manifest.readable(replay.formatVersion())) {
            return new ReplayCompatibility.UnsupportedFormat(replay.formatVersion(), manifest.current());
        }
        if (!adapter.adapterId().equals(replay.adapterId())
                || adapter.protocolVersion() != replay.protocolVersion()) {
            return new ReplayCompatibility.AdapterMissing(replay.adapterId(), replay.protocolVersion());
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
