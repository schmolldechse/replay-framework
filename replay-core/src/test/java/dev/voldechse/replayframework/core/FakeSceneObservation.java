package dev.voldechse.replayframework.core;

import dev.voldechse.replayframework.adapter.SceneObservation;
import dev.voldechse.replayframework.api.recording.RecordingScope;

/** Observation without eyes: its watches cover the requested scope. */
public final class FakeSceneObservation implements SceneObservation {

    @Override
    public Watch watch(Request request) {
        RecordingScope scope = request.scope();
        return new Watch() {
            @Override
            public RecordingScope coverage() {
                return scope;
            }

            @Override
            public java.util.Set<dev.voldechse.replayframework.format.track.TrackSubject> subjects() {
                return java.util.Set.of();
            }

            @Override
            public void close() {
            }
        };
    }
}
