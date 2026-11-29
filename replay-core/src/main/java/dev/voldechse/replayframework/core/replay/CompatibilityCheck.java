package dev.voldechse.replayframework.core.replay;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import java.util.Objects;
import java.util.Set;

/**
 * The one place that decides whether a replay can be played with the active
 * adapter. See {@code docs/format-versioning.md}.
 *
 * <p>{@link #of(ReplayManifest, AdapterDescriptor)} is the complete check.
 * {@link #ofCatalog(Identity, AdapterDescriptor)} uses only what the catalog
 * stores, for listings without fetching the manifest; it cannot see
 * features or the registry fingerprint, which the complete check adds when
 * the replay is opened.</p>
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
        ReplayCompatibility catalog = ofCatalog(Identity.of(manifest), adapter);
        if (!catalog.playable()) {
            return catalog;
        }
        Set<String> unknown = ReplayFeatures.unknownRequired(manifest);
        if (!unknown.isEmpty()) {
            return ReplayCompatibility.UnknownRequiredFeatures.of(unknown);
        }
        if (!adapter.registryFingerprint().equals(manifest.registryFingerprint())) {
            return new ReplayCompatibility.AdapterMismatch(
                    "the packet registry differs from the one the replay was recorded with");
        }
        return PLAYABLE;
    }

    /**
     * Checks a replay by the identity the catalog stores.
     *
     * @param replay the replay's identity
     * @param adapter the active adapter
     * @return the result; features and the registry fingerprint are not checked
     */
    public static ReplayCompatibility ofCatalog(Identity replay, AdapterDescriptor adapter) {
        Objects.requireNonNull(replay, "replay");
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
    public record Identity(int formatVersion, String adapterId, int protocolVersion, int payloadVersion) {
        /** Validates the adapter identifier. */
        public Identity {
            Objects.requireNonNull(adapterId, "adapterId");
        }

        static Identity of(ReplayManifest manifest) {
            return new Identity(manifest.format(), manifest.adapterId(),
                    manifest.protocolVersion(), manifest.payloadVersion());
        }
    }
}
