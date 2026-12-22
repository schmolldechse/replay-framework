package dev.voldechse.replayframework.format.manifest;

import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.Presence;
import dev.voldechse.replayframework.format.track.SubjectSpec;
import dev.voldechse.replayframework.format.track.SubjectTrack;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.WorldDimension;
import dev.voldechse.replayframework.format.track.WorldTrack;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ManifestTracksTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final TrackSpec GLOBAL = new GlobalTrack(new TrackId(0));
    private static final TrackSpec OVERWORLD_TRACK = new WorldTrack(
            new TrackId(1), OVERWORLD, new WorldDimension("minecraft:overworld", -64, 384));
    private static final TrackSpec ALEX = new SubjectTrack(
            new TrackId(2),
            new SubjectSpec.Player(UUID.fromString("00000000-0000-0000-0000-00000000000a"), "Alex"),
            List.of());

    @Test
    void typedSpecificationsCarryOnlyTheirOwnMetadata() {
        assertThrows(IllegalArgumentException.class, () -> new WorldTrack(
                new TrackId(0), " ", new WorldDimension("minecraft:overworld", -64, 384)));
        assertThrows(IllegalArgumentException.class, () -> new SubjectTrack(
                new TrackId(0),
                new SubjectSpec.Player(UUID.randomUUID(), "Alex"),
                List.of(
                        new Presence(10L, OptionalLong.empty()),
                        new Presence(0L, OptionalLong.empty()))));
        assertEquals("tracks/2", ALEX.directory());
    }

    @Test
    void manifestRoundTripsTracksAndBindsEveryFileToOne() throws Exception {
        ReplayManifest manifest = manifest(List.of(GLOBAL, OVERWORLD_TRACK, ALEX), List.of(
                file(ReplayManifest.ArtifactType.INDEX, "tracks/0/index.bin"),
                file(ReplayManifest.ArtifactType.INDEX, "tracks/1/index.bin"),
                file(ReplayManifest.ArtifactType.SEGMENT, "tracks/1/segments/00000000.segment"),
                file(ReplayManifest.ArtifactType.INDEX, "tracks/2/index.bin"),
                file(ReplayManifest.ArtifactType.CHECKPOINT, "tracks/2/checkpoints/00000000.checkpoint")));
        ReplayManifestCodec codec = new ReplayManifestCodec();

        ReplayManifest decoded = codec.decode(codec.encode(manifest));

        assertEquals(manifest, decoded);
        assertEquals(Optional.of(ALEX), decoded.track(2));
        assertEquals(2, decoded.files(OVERWORLD_TRACK).size());
        assertEquals("segments/00000000.segment", decoded.files(OVERWORLD_TRACK).get(1).trackPath());
    }

    @Test
    void manifestRejectsInconsistentTracks() {
        var index0 = file(ReplayManifest.ArtifactType.INDEX, "tracks/0/index.bin");
        assertThrows(IllegalArgumentException.class,
                () -> manifest(List.of(GLOBAL), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> manifest(List.of(GLOBAL), List.of(index0,
                        file(ReplayManifest.ArtifactType.INDEX, "tracks/9/index.bin"))));
        assertThrows(IllegalArgumentException.class,
                () -> manifest(List.of(GLOBAL, new GlobalTrack(new TrackId(1))), List.of(index0,
                        file(ReplayManifest.ArtifactType.INDEX, "tracks/1/index.bin"))));
        assertThrows(IllegalArgumentException.class,
                () -> file(ReplayManifest.ArtifactType.INDEX, "index.bin"));
        assertThrows(IllegalArgumentException.class,
                () -> file(ReplayManifest.ArtifactType.SEGMENT, "tracks/01/segments/0.segment"));
    }

    private static ReplayManifest manifest(
            List<TrackSpec> tracks, List<ReplayManifest.ArtifactFile> files) {
        return ReplayManifest.of(
                "123e4567-e89b-12d3-a456-426614174000", "paper-26.2", 776, "registry",
                1, 1_000L, BarrierTimeline.ofTimes(List.of(0L)), tracks, files);
    }

    private static ReplayManifest.ArtifactFile file(ReplayManifest.ArtifactType type, String path) {
        return new ReplayManifest.ArtifactFile(type, path, 1L, "0".repeat(64));
    }
}
