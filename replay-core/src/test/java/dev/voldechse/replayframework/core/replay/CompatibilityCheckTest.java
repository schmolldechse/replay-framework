package dev.voldechse.replayframework.core.replay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.core.artifact.FakeStorage;
import dev.voldechse.replayframework.core.artifact.ReplayStores.Whereabouts;
import dev.voldechse.replayframework.core.port.ReplayCatalogStub;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CompatibilityCheckTest {

    private static final String FINGERPRINT = "a".repeat(64);
    private static final FakeStorage ELSEWHERE = new FakeStorage();
    private static final AdapterDescriptor ADAPTER =
            new AdapterDescriptor("paper-26.3", 776, 3, FINGERPRINT, 2, Set.of(776));

    @Test
    void replayOfTheActiveAdapterIsPlayable() {
        assertTrue(CompatibilityCheck.of(manifest(1, "paper-26.3", 776, 3, FINGERPRINT), ADAPTER)
                .playable());
        assertTrue(CompatibilityCheck.of(manifest(1, "paper-26.3", 776, 2, FINGERPRINT), ADAPTER)
                .playable());
    }

    @Test
    void replayOfAnotherMinecraftVersionNeedsItsAdapter() {
        ReplayCompatibility result = CompatibilityCheck.of(
                manifest(1, "paper-26.2", 775, 1, FINGERPRINT), ADAPTER);

        assertEquals(new ReplayCompatibility.AdapterMissing("paper-26.2", 775), result);
    }

    @Test
    void afterAHotfixWithAnotherProtocolOldRecordingsWaitForATest() {
        AdapterDescriptor untested = new AdapterDescriptor("paper-26.3", 777, 3, FINGERPRINT, 2, Set.of(776));

        ReplayCompatibility refused = new ReplayCompatibility.ProtocolUntested(776, 777);
        assertEquals(refused, CompatibilityCheck.of(manifest(1, "paper-26.3", 776, 3, FINGERPRINT), untested));
        assertEquals(refused, CompatibilityCheck.ofCatalog(
                row(manifest(1, "paper-26.3", 776, 3, FINGERPRINT)),
                Map.of(ELSEWHERE.id(), Whereabouts.HERE), untested));
        assertTrue(CompatibilityCheck.of(manifest(1, "paper-26.3", 777, 3, FINGERPRINT), untested).playable(),
                "what the hotfix server recorded itself");
    }

    @Test
    void recordingsOfTestedProtocolsAreInterchangeable() {
        AdapterDescriptor release = new AdapterDescriptor("paper-26.3", 776, 3, FINGERPRINT, 2, Set.of(776, 777));
        AdapterDescriptor hotfix = new AdapterDescriptor("paper-26.3", 777, 3, FINGERPRINT, 2, Set.of(776, 777));

        assertTrue(CompatibilityCheck.of(manifest(1, "paper-26.3", 776, 3, FINGERPRINT), hotfix).playable());
        assertTrue(CompatibilityCheck.of(manifest(1, "paper-26.3", 777, 3, FINGERPRINT), release).playable());
        assertInstanceOf(ReplayCompatibility.AdapterMismatch.class, CompatibilityCheck.of(
                manifest(1, "paper-26.3", 776, 3, "b".repeat(64)), hotfix), "the packet registry still has to match");
    }

    @Test
    void payloadOutsideTheAdapterRangeIsAMismatch() {
        assertInstanceOf(ReplayCompatibility.AdapterMismatch.class, CompatibilityCheck.of(
                manifest(1, "paper-26.3", 776, 1, FINGERPRINT), ADAPTER));
        assertInstanceOf(ReplayCompatibility.AdapterMismatch.class, CompatibilityCheck.of(
                manifest(1, "paper-26.3", 776, 4, FINGERPRINT), ADAPTER));
    }

    @Test
    void differentPacketRegistryIsAMismatch() {
        assertInstanceOf(ReplayCompatibility.AdapterMismatch.class, CompatibilityCheck.of(
                manifest(1, "paper-26.3", 776, 3, "b".repeat(64)), ADAPTER));
    }

    @Test
    void catalogCheckRejectsNewerFormats() {
        ReplayCompatibility result = CompatibilityCheck.ofCatalog(
                row(manifest(2, "paper-26.3", 776, 3, FINGERPRINT)),
                Map.of(ELSEWHERE.id(), Whereabouts.HERE), ADAPTER);

        assertEquals(new ReplayCompatibility.UnsupportedFormat(2, 1), result);
    }

    @Test
    void catalogCheckNamesAStoreThatIsNotHereBeforeAnythingElse() {
        ReplayRepository.ReplayRow replay = row(manifest(1, "paper-26.2", 775, 1, FINGERPRINT));

        assertEquals(new ReplayCompatibility.StoreMissing(ELSEWHERE.id().toString()),
                CompatibilityCheck.ofCatalog(replay, Map.of(ELSEWHERE.id(), Whereabouts.MISSING), ADAPTER));
        assertEquals(new ReplayCompatibility.StoreUnreachable(ELSEWHERE.id().toString()),
                CompatibilityCheck.ofCatalog(replay, Map.of(ELSEWHERE.id(), Whereabouts.UNREACHABLE), ADAPTER));
        assertEquals(new ReplayCompatibility.AdapterMissing("paper-26.2", 775),
                CompatibilityCheck.ofCatalog(replay, Map.of(ELSEWHERE.id(), Whereabouts.HERE), ADAPTER));
    }

    private static ReplayRepository.ReplayRow row(ReplayManifest manifest) {
        return ReplayCatalogStub.available(manifest, "0".repeat(64), ELSEWHERE.id())
                .find(ReplayId.parse(manifest.replayId())).orElseThrow();
    }

    private static ReplayManifest manifest(
            int format, String adapterId, int protocol, int payload, String fingerprint) {
        return new ReplayManifest(
                format, Set.of(), Set.of(), "123e4567-e89b-12d3-a456-426614174000", adapterId, protocol,
                fingerprint, payload, 0L, BarrierTimeline.ofTimes(List.of(0L)), List.of(new GlobalTrack(new TrackId(0))),
                List.of(new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.INDEX, "tracks/0/index.bin", 1L, "0".repeat(64))));
    }
}
