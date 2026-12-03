package dev.voldechse.replayframework.core.report;

import dev.voldechse.replayframework.api.diagnostics.PublishedReport;
import dev.voldechse.replayframework.api.diagnostics.ReplayDiagnosticsService;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspectionService;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionService;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.core.inspect.DefaultPacketInspectionService;
import dev.voldechse.replayframework.core.inspect.remote.DefaultRemoteInspectionService;
import java.util.Objects;
import java.util.concurrent.CompletionStage;

/** Public diagnostics facade over reports, their publisher and packet inspection. */
public final class DefaultReplayDiagnosticsService implements ReplayDiagnosticsService, AutoCloseable {

    private final ReplayReportBuilder replays;
    private final SessionReportCodec sessions;
    private final ReportPublisher publisher;
    private final DefaultPacketInspectionService inspection;
    private final DefaultRemoteInspectionService remote;

    /**
     * Creates the service.
     *
     * @param replays builds replay reports
     * @param sessions captures sessions
     * @param publisher publishes reports
     * @param inspection opens replays for packet inspection
     * @param remote opens inspections for browsers
     */
    public DefaultReplayDiagnosticsService(
            ReplayReportBuilder replays,
            SessionReportCodec sessions,
            ReportPublisher publisher,
            DefaultPacketInspectionService inspection,
            DefaultRemoteInspectionService remote) {
        this.replays = Objects.requireNonNull(replays, "replays");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.publisher = Objects.requireNonNull(publisher, "publisher");
        this.inspection = Objects.requireNonNull(inspection, "inspection");
        this.remote = Objects.requireNonNull(remote, "remote");
    }

    @Override
    public CompletionStage<byte[]> replayReport(ReplayId replayId) {
        return replays.build(replayId);
    }

    @Override
    public byte[] sessionReport(PlaybackSession session) {
        return sessions.encode(session);
    }

    @Override
    public CompletionStage<PublishedReport> publishReplayReport(ReplayId replayId) {
        return replays.build(replayId)
                .thenCompose(report -> publisher.publish(PublishedReport.Kind.REPLAY, replayId, report));
    }

    @Override
    public CompletionStage<PublishedReport> publishSessionReport(PlaybackSession session) {
        byte[] report = sessions.encode(session);
        return publisher.publish(PublishedReport.Kind.SESSION, session.replayId(), report);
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
        // Browsers hear of the shutdown before the inspections close under them.
        try (publisher; inspection; remote) {
            // Closed in reverse order of the list.
        }
    }
}
