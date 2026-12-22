package dev.voldechse.replayframework.core.playback.track;

import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The artifacts of one track, checked against its index. */
public final class TrackArtifacts {

    private static final Pattern SEGMENT_PATH =
            Pattern.compile("segments/([0-9]+)\\.segment");
    private static final Pattern CHECKPOINT_PATH =
            Pattern.compile("checkpoints/([0-9]+)\\.checkpoint");

    private TrackArtifacts() {
    }

    /**
     * The segments of a track with their time windows, which its index
     * declares. A track may have no segments; then its index holds only
     * barrier positions.
     *
     * @param manifest the replay's manifest
     * @param track a track of the manifest
     * @param index the track's index
     * @return the segments by ordinal
     * @throws CorruptReplayArtifactException when index and manifest disagree
     */
    public static List<SegmentCache.SegmentRef> segments(
            ReplayManifest manifest,
            TrackSpec track,
            ReplayIndex index) throws CorruptReplayArtifactException {
        if (manifest.barriers().size() != index.points().size()) {
            throw corrupt("index and manifest disagree on the number of barriers");
        }
        Map<Integer, ReplayManifest.ArtifactFile> filesByOrdinal = new HashMap<>();
        for (ReplayManifest.ArtifactFile artifact : manifest.files(track)) {
            if (artifact.type() != ReplayManifest.ArtifactType.SEGMENT) {
                continue;
            }
            int ordinal = parseOrdinal(artifact.trackPath(), SEGMENT_PATH, "segment");
            if (filesByOrdinal.putIfAbsent(ordinal, artifact) != null) {
                throw corrupt("duplicate segment ordinal: " + ordinal);
            }
        }
        List<SegmentWindow> windows = index.segments();
        if (filesByOrdinal.size() != windows.size()) {
            throw corrupt("index and manifest disagree on the segments of the track");
        }
        List<SegmentCache.SegmentRef> result = new ArrayList<>(windows.size());
        for (int ordinal = 0; ordinal < windows.size(); ordinal++) {
            ReplayManifest.ArtifactFile file = filesByOrdinal.get(ordinal);
            if (file == null) {
                throw corrupt("index references a missing segment artifact: " + ordinal);
            }
            SegmentWindow window = windows.get(ordinal);
            if (window.endNanos() > manifest.durationNanos()) {
                throw corrupt("segment exceeds replay duration: " + ordinal);
            }
            result.add(new SegmentCache.SegmentRef(ordinal, file, window.startNanos(), window.endNanos()));
        }
        return List.copyOf(result);
    }

    /** The checkpoint artifacts by barrier ordinal; they are exactly the barriers the index declares as stored. */
    static Map<Integer, ReplayManifest.ArtifactFile> checkpoints(
            ReplayManifest manifest,
            TrackSpec track,
            ReplayIndex index) throws CorruptReplayArtifactException {
        Map<Integer, ReplayManifest.ArtifactFile> result = new HashMap<>();
        for (ReplayManifest.ArtifactFile artifact : manifest.files(track)) {
            if (artifact.type() != ReplayManifest.ArtifactType.CHECKPOINT) {
                continue;
            }
            int ordinal = parseOrdinal(artifact.trackPath(), CHECKPOINT_PATH, "checkpoint");
            if (result.putIfAbsent(ordinal, artifact) != null) {
                throw corrupt("duplicate checkpoint ordinal: " + ordinal);
            }
        }
        int stored = 0;
        for (int ordinal = 0; ordinal < index.points().size(); ordinal++) {
            boolean declared = index.points().get(ordinal).checkpointStored();
            if (declared != result.containsKey(ordinal)) {
                throw corrupt("index and manifest disagree on checkpoint " + ordinal);
            }
            if (declared) {
                stored++;
            }
        }
        if (stored != result.size()) {
            throw corrupt("manifest has a checkpoint artifact the index does not declare");
        }
        return Map.copyOf(result);
    }

    private static int parseOrdinal(String path, Pattern pattern, String type)
            throws CorruptReplayArtifactException {
        Matcher matcher = pattern.matcher(path);
        if (!matcher.matches()) {
            throw corrupt("invalid " + type + " artifact path: " + path);
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException exception) {
            throw corrupt(type + " ordinal is outside the supported range: " + path);
        }
    }

    private static CorruptReplayArtifactException corrupt(String message) {
        return new CorruptReplayArtifactException(message);
    }
}
