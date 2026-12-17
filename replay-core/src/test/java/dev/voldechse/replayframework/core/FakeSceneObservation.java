package dev.voldechse.replayframework.core;

import dev.voldechse.replayframework.adapter.Contributions;
import java.util.Optional;
import dev.voldechse.replayframework.adapter.SceneObservation;
import dev.voldechse.replayframework.api.recording.RecordingScope;

/** Observation without eyes: its watches cover the requested scope. */
public final class FakeSceneObservation implements SceneObservation {

    @Override
    public Optional<String> refusal(Object packet, boolean global) {
        return Optional.empty();
    }

    @Override
    public Watch watch(Request request) {
        RecordingScope scope = request.scope();
        return new Watch() {
            @Override
            public RecordingScope coverage() {
                return scope;
            }

            @Override
            public Contributions.Handle contribute(Contributions.Spec contribution) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Contributions.State contributed() {
                return Contributions.NONE;
            }

            @Override
            public void close() {
            }
        };
    }
}
