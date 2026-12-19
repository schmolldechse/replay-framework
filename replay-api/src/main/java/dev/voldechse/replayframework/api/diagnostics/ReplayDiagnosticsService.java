package dev.voldechse.replayframework.api.diagnostics;

import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspectionService;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionService;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import java.util.concurrent.CompletionStage;

/**
 * Builds diagnostics reports and publishes them for the web viewer.
 *
 * <p>A published report is encrypted with a key of its own; the store it is
 * written to never sees the plaintext. Where it is written is the
 * runtime's {@code diagnostics} configuration. Reports are not anonymous:
 * they hold player and world names.</p>
 *
 * <p>Checking who may publish, telling them the result and recording who
 * did is the caller's task.</p>
 */
public interface ReplayDiagnosticsService {

    /**
     * Analyzes a stored replay. One replay report is built at a time; a
     * call while another is running fails.
     *
     * @param replayId a published replay
     * @return the report as {@code report.json}, UTF-8
     */
    CompletionStage<byte[]> replayReport(ReplayId replayId);

    /**
     * The measurements of a playback session at this moment.
     *
     * @param session an open session
     * @return the session report as UTF-8 JSON
     */
    byte[] sessionReport(PlaybackSession session);

    /**
     * Builds and publishes the report of a stored replay.
     *
     * @param replayId a published replay
     * @return where the report went
     */
    CompletionStage<PublishedReport> publishReplayReport(ReplayId replayId);

    /**
     * Publishes the measurements of a playback session at this moment.
     *
     * @param session an open session
     * @return where the report went
     */
    CompletionStage<PublishedReport> publishSessionReport(PlaybackSession session);

    /**
     * The retries and isolated packet errors of recording since this server started.
     *
     * @return the counts at this moment and the latest incident
     */
    RecordingIncidents recordingIncidents();

    /**
     * Looking at single packets of stored replays.
     *
     * @return the inspection service; switched off unless configured
     */
    PacketInspectionService inspection();

    /**
     * Inspecting stored replays from a browser, through a relay.
     *
     * @return the remote inspection service; unavailable unless configured
     */
    RemoteInspectionService remoteInspection();
}
