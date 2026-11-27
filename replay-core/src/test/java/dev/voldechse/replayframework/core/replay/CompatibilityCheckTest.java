package dev.voldechse.replayframework.core.replay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CompatibilityCheckTest {

    private static final String FINGERPRINT = "a".repeat(64);
    private static final AdapterDescriptor ADAPTER =
            new AdapterDescriptor("paper-26.3", 776, 3, FINGERPRINT, 2);

    @Test
    void replayOfTheActiveAdapterIsPlayable() {
        assertTrue(CompatibilityCheck.of(manifest(1, Set.of(), "paper-26.3", 776, 3, FINGERPRINT), ADAPTER)
                .playable());
        assertTrue(CompatibilityCheck.of(manifest(1, Set.of(), "paper-26.3", 776, 2, FINGERPRINT), ADAPTER)
                .playable());
    }

    @Test
    void replayOfAnotherMinecraftVersionNeedsItsAdapter() {
        ReplayCompatibility result = CompatibilityCheck.of(
                manifest(1, Set.of(), "paper-26.2", 775, 1, FINGERPRINT), ADAPTER);

        assertEquals(new ReplayCompatibility.AdapterMissing("paper-26.2", 775), result);
    }

    @Test
    void payloadOutsideTheAdapterRangeIsAMismatch() {
        assertInstanceOf(ReplayCompatibility.AdapterMismatch.class, CompatibilityCheck.of(
                manifest(1, Set.of(), "paper-26.3", 776, 1, FINGERPRINT), ADAPTER));
        assertInstanceOf(ReplayCompatibility.AdapterMismatch.class, CompatibilityCheck.of(
                manifest(1, Set.of(), "paper-26.3", 776, 4, FINGERPRINT), ADAPTER));
    }

    @Test
    void differentPacketRegistryIsAMismatch() {
        assertInstanceOf(ReplayCompatibility.AdapterMismatch.class, CompatibilityCheck.of(
                manifest(1, Set.of(), "paper-26.3", 776, 3, "b".repeat(64)), ADAPTER));
    }

    @Test
    void unknownRequiredFeaturesAreNamed() {
        ReplayCompatibility result = CompatibilityCheck.of(
                manifest(1, Set.of("zeta", "alpha"), "paper-26.3", 776, 3, FINGERPRINT), ADAPTER);

        assertEquals(ReplayCompatibility.UnknownRequiredFeatures.of(Set.of("alpha", "zeta")), result);
        assertEquals("the replay requires unknown features alpha, zeta", result.describe());
    }

    @Test
    void catalogCheckRejectsNewerFormats() {
        ReplayCompatibility result = CompatibilityCheck.ofCatalog(
                new CompatibilityCheck.Identity(2, "paper-26.3", 776, 3), ADAPTER);

        assertEquals(new ReplayCompatibility.UnsupportedFormat(2, 1), result);
    }

    private static ReplayManifest manifest(
            int format, Set<String> required, String adapterId, int protocol, int payload, String fingerprint) {
        return new ReplayManifest(
                format, required, Set.of(), "123e4567-e89b-12d3-a456-426614174000", adapterId, protocol,
                fingerprint, payload, 0L, List.of(TrackDescriptor.global(0)),
                List.of(new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.INDEX, "tracks/0/index.bin", 1L, "0".repeat(64))));
    }
}
