package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.SceneObservation;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.recording.RecordingRequest;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionStage;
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

    /** Places the adapter's virtual observers, which deliver the recording's scene. */
    void open(DefaultRecordingSession session, RecordingRequest request) {
        // Named before the watch opens, so no observed packet can arrive
        // at a session that does not know its observation yet.
        SceneObservation.Request observationRequest = observationRequest(session.id(), request);
        session.observation(observationRequest.observationId());
        watches.put(session.id(), adapter.sceneObservation().watch(observationRequest));
    }

    /**
     * The scope a checkpoint must cover. A checkpoint must hold what the
     * stream after it refers to, which is everything the observers see at
     * that moment; observers that follow players move, so it is asked each
     * time. The watch is open before the first checkpoint, so it always exists.
     */
    RecordingScope checkpointScope(RecordingSessionId sessionId) {
        SceneObservation.Watch watch = watches.get(sessionId);
        if (watch == null) {
            throw new IllegalStateException("recording has no watch: " + sessionId);
        }
        return watch.coverage();
    }

    /** The subjects whose state a recording keeps now; a checkpoint holds the state of exactly these. */
    Set<TrackSubject> checkpointSubjects(RecordingSessionId sessionId) {
        SceneObservation.Watch watch = watches.get(sessionId);
        if (watch == null) {
            throw new IllegalStateException("recording has no watch: " + sessionId);
        }
        return watch.subjects();
    }

    /** Completes once the watch observed its first tick and populated its subjects. */
    CompletionStage<Void> ready(RecordingSessionId sessionId) {
        SceneObservation.Watch watch = watches.get(sessionId);
        if (watch == null) {
            throw new IllegalStateException("recording has no watch: " + sessionId);
        }
        return watch.ready();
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
