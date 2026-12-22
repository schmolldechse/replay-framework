package dev.voldechse.replayframework.core;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;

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
            public java.util.Set<TrackSubject> subjects() {
                return java.util.Set.of();
            }

            @Override
            public void close() {
            }
        };
    }
}
