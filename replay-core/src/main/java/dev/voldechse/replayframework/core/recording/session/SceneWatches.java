package dev.voldechse.replayframework.core.recording.session;

import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.recording.RecordingRequest;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The scene watches of the recordings: the adapter's virtual observers that
 * deliver a recording's scene, opened when the recording becomes active and
 * closed when its sink is removed.
 */
final class SceneWatches {
    private final ReplayAdapter adapter;
    private final Map<RecordingSessionId, SceneObservation.Watch> watches = new ConcurrentHashMap<>();

    SceneWatches(ReplayAdapter adapter) {
        this.adapter = Objects.requireNonNull(adapter, "adapter");
    }

    /**
     * Places the adapter's virtual observers, which deliver the recording's scene.
     *
     * @return the watch, which says what a checkpoint of the recording must cover
     */
    SceneObservation.Watch open(DefaultRecordingSession session, RecordingRequest request) {
        // Named before the watch opens, so no observed packet can arrive
        // at a session that does not know its observation yet.
        SceneObservation.Request observationRequest = observationRequest(session.id(), request);
        session.observation(observationRequest.observationId());
        SceneObservation.Watch watch = adapter.sceneObservation().watch(observationRequest);
        watches.put(session.id(), watch);
        return watch;
    }

    /** Closes the watch of a recording, if it has one. */
    void close(RecordingSessionId sessionId) {
        SceneObservation.Watch watch = watches.remove(sessionId);
        if (watch != null) {
            watch.close();
        }
    }

    /** The observation of a recording is named after its session. */
    private static SceneObservation.Request observationRequest(
            RecordingSessionId sessionId, RecordingRequest request) {
        return new SceneObservation.Request(
                sessionId.value(),
                request.scope(),
                request.participants(),
                request.options().observers(),
                request.options().scoreboard());
    }
}
