package dev.voldechse.replayframework.core;

import dev.voldechse.replayframework.adapter.Coverage;
import dev.voldechse.replayframework.adapter.SceneObservation;

/** Observation without eyes: its watches see nothing. */
public final class FakeSceneObservation implements SceneObservation {

    @Override
    public Watch watch(Request request) {
        return new Watch() {
            @Override
            public Coverage coverage() {
                return Coverage.NOTHING;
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
