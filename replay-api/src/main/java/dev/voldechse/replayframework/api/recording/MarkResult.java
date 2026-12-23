package dev.voldechse.replayframework.api.recording;

/** What became of a marker handed to {@link RecordingSession#mark}. */
public enum MarkResult {
    /** The marker is part of the recording. */
    KEPT,
    /** The recording is not running, so it takes no marker. */
    NOT_RECORDING,
    /** The replay already has {@link dev.voldechse.replayframework.api.marker.ReplayMarkers#MAX_MARKERS} markers. */
    LIMIT_REACHED,
    /** The data is longer than {@link dev.voldechse.replayframework.api.marker.ReplayMarkers#MAX_DATA_LENGTH}. */
    TOO_LARGE;

    /** {@return whether the marker was kept} */
    public boolean kept() {
        return this == KEPT;
    }
}
