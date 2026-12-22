package dev.voldechse.replayframework.core.report;

import dev.voldechse.replayframework.api.diagnostics.PublishedReport;
import dev.voldechse.replayframework.api.diagnostics.RecordingIncidents;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.api.diagnostics.ReplayDiagnosticsService;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspectionService;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionService;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.inspect.DefaultPacketInspectionService;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;

/** Public diagnostics facade over reports, their publisher and packet inspection. */
public final class DefaultReplayDiagnosticsService implements ReplayDiagnosticsService, AutoCloseable {

    private final ReplayReportBuilder replays;
    private final SessionReportCodec sessions;
    private final ReportPublisher publisher;
    private final DefaultPacketInspectionService inspection;
    private final RemoteInspectionService remote;
    private final ReplayDiagnostics incidents;
    private final Executor executor;

    /**
     * Creates the service.
     *
     * @param replays builds replay reports
     * @param sessions captures sessions
     * @param publisher publishes reports
     * @param inspection opens replays for packet inspection
     * @param remote opens inspections for browsers; its sessions are ended by
     *               whoever owns them, before this service is closed
     * @param incidents counts the retries and packet errors of recording
     * @param executor builds and publishes the reports
     */
    public DefaultReplayDiagnosticsService(
            ReplayReportBuilder replays,
            SessionReportCodec sessions,
            ReportPublisher publisher,
            DefaultPacketInspectionService inspection,
            RemoteInspectionService remote,
            ReplayDiagnostics incidents,
            Executor executor) {
        this.executor = Objects.requireNonNull(executor, "executor");
        this.incidents = Objects.requireNonNull(incidents, "incidents");
        this.replays = Objects.requireNonNull(replays, "replays");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.publisher = Objects.requireNonNull(publisher, "publisher");
        this.inspection = Objects.requireNonNull(inspection, "inspection");
        this.remote = Objects.requireNonNull(remote, "remote");
    }

    @Override
    public CompletionStage<byte[]> replayReport(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        return Background.supply(executor, replayId, () -> replays.build(replayId));
    }

    @Override
    public byte[] sessionReport(PlaybackSession session) {
        return sessions.encode(session);
    }

    @Override
    public CompletionStage<PublishedReport> publishReplayReport(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        return Background.supply(executor, replayId, () ->
                publisher.publish(PublishedReport.Kind.REPLAY, replayId, replays.build(replayId)));
    }

    @Override
    public CompletionStage<PublishedReport> publishSessionReport(PlaybackSession session) {
        byte[] report = sessions.encode(session);
        ReplayId replayId = session.replayId();
        return Background.supply(executor, replayId, () ->
                publisher.publish(PublishedReport.Kind.SESSION, replayId, report));
    }

    @Override
    public RecordingIncidents recordingIncidents() {
        return incidents.recordingIncidents();
    }

    @Override
    public PacketInspectionService inspection() {
        return inspection;
    }

    @Override
    public RemoteInspectionService remoteInspection() {
        return remote;
    }

    @Override
    public void close() {
        try (publisher; inspection) {
            // Closed in reverse order of the list.
        }
    }
}
