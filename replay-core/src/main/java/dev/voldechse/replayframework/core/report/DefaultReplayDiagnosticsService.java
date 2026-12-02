package dev.voldechse.replayframework.core.report;

import dev.voldechse.replayframework.api.diagnostics.PublishedReport;
import dev.voldechse.replayframework.api.diagnostics.ReplayDiagnosticsService;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import java.util.Objects;
import java.util.concurrent.CompletionStage;

/** Public diagnostics facade over the report builder, the session codec and the publisher. */
public final class DefaultReplayDiagnosticsService implements ReplayDiagnosticsService, AutoCloseable {

    private final ReplayReportBuilder replays;
    private final SessionReportCodec sessions;
    private final ReportPublisher publisher;

    /**
     * Creates the service.
     *
     * @param replays builds replay reports
     * @param sessions captures sessions
     * @param publisher publishes reports
     */
    public DefaultReplayDiagnosticsService(
            ReplayReportBuilder replays, SessionReportCodec sessions, ReportPublisher publisher) {
        this.replays = Objects.requireNonNull(replays, "replays");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.publisher = Objects.requireNonNull(publisher, "publisher");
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
    public void close() {
        publisher.close();
    }
}
