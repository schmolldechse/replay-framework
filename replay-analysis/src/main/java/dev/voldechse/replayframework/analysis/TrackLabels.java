package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import dev.voldechse.replayframework.format.track.TrackNames;
import java.util.List;
import java.util.Map;

/**
 * The names a report shows for the tracks, from {@link TrackNames}. Applied to
 * the recording diagnostics as well, so the report names a track the same way
 * wherever it appears.
 */
final class TrackLabels {

    private final Map<Integer, String> labels;

    private TrackLabels(Map<Integer, String> labels) {
        this.labels = labels;
    }

    static TrackLabels of(List<TrackDescriptor> tracks) {
        return new TrackLabels(TrackNames.of(tracks));
    }

    String label(int trackId) {
        return labels.get(trackId);
    }

    /** The diagnostics with these labels; a track the manifest does not know gets none. */
    RecordingDiagnostics apply(RecordingDiagnostics diagnostics) {
        List<RecordingDiagnostics.TrackStatistics> tracks = diagnostics.tracks().stream()
                .map(track -> new RecordingDiagnostics.TrackStatistics(
                        track.id(), track.kind(), labels.getOrDefault(track.id(), ""), track.frames(),
                        track.payloadBytes(), track.peakFramesPerTick(), track.checkpoints(), track.segments(),
                        track.topPackets()))
                .toList();
        return new RecordingDiagnostics(
                diagnostics.schema(), diagnostics.environment(), diagnostics.limits(), diagnostics.packets(),
                tracks, diagnostics.health(), diagnostics.timeline());
    }
}
