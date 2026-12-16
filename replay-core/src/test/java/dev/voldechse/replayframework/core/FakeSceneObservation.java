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
            public void close() {
            }
        };
    }
}
