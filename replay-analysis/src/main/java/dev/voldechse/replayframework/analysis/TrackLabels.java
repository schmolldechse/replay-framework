package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The labels a report shows for the tracks: those of
 * {@link RecordingDiagnostics#trackLabel}, with the entities that lost their
 * custom name numbered in track order so they stay apart. The numbers mean
 * nothing outside one report. Applied to the recording diagnostics as well,
 * which may have been written with the custom names.
 */
final class TrackLabels {

    private final Map<Integer, String> labels;

    private TrackLabels(Map<Integer, String> labels) {
        this.labels = labels;
    }

    static TrackLabels of(List<TrackDescriptor> tracks) {
        Map<Integer, String> labels = new HashMap<>();
        int unnamed = 0;
        for (TrackDescriptor track : tracks) {
            String label = RecordingDiagnostics.trackLabel(track);
            boolean entity = track.subject()
                    .map(subject -> subject.kind() == TrackSubject.Kind.ENTITY)
                    .orElse(false);
            if (entity && label.equals(RecordingDiagnostics.UNNAMED_ENTITY)) {
                label = label + " " + ++unnamed;
            }
            labels.put(track.id(), label);
        }
        return new TrackLabels(labels);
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
