package dev.voldechse.replayframework.runtime;

import dev.voldechse.replayframework.api.contribution.ContributionService;
import dev.voldechse.replayframework.api.ReplayFramework;
import dev.voldechse.replayframework.api.ReplayDefaults;
import dev.voldechse.replayframework.api.diagnostics.ReplayDiagnosticsService;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.marker.MarkerService;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import dev.voldechse.replayframework.api.metadata.editor.MetadataEditorService;
import dev.voldechse.replayframework.api.playback.PlaybackService;
import dev.voldechse.replayframework.api.recording.RecordingService;
import dev.voldechse.replayframework.api.replay.ReplayService;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Runtime-owned implementation of the public framework facade. */
public final class DefaultReplayFramework implements ReplayFramework, AutoCloseable {
    private final RecordingService recordings;
    private final ReplayDefaults defaults;
    private final PlaybackService playbacks;
    private final ReplayService replays;
    private final ReplayMetadataService metadata;
    private final MarkerService markers;
    private final ContributionService contributions;
    private final MetadataEditorService metadataEditor;
    private final ReplayEventPublisher events;
    private final ReplayDiagnosticsService diagnostics;
    private final Runnable shutdown;
    private final AtomicBoolean closed = new AtomicBoolean();

    DefaultReplayFramework(
            RecordingService recordings,
            ReplayDefaults defaults,
            PlaybackService playbacks,
            ReplayService replays,
            ReplayMetadataService metadata,
            MarkerService markers,
            ContributionService contributions,
            MetadataEditorService metadataEditor,
            ReplayEventPublisher events,
            ReplayDiagnosticsService diagnostics,
            Runnable shutdown) {
        this.recordings = Objects.requireNonNull(recordings, "recordings");
        this.defaults = Objects.requireNonNull(defaults, "defaults");
        this.playbacks = Objects.requireNonNull(playbacks, "playbacks");
        this.replays = Objects.requireNonNull(replays, "replays");
        this.metadata = Objects.requireNonNull(metadata, "metadata");
        this.markers = Objects.requireNonNull(markers, "markers");
        this.contributions = Objects.requireNonNull(contributions, "contributions");
        this.metadataEditor = Objects.requireNonNull(metadataEditor, "metadataEditor");
        this.events = Objects.requireNonNull(events, "events");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.shutdown = Objects.requireNonNull(shutdown, "shutdown");
    }

    @Override
    public ReplayDefaults defaults() {
        return defaults;
    }

    @Override
    public RecordingService recordings() {
        return recordings;
    }

    @Override
    public PlaybackService playbacks() {
        return playbacks;
    }

    @Override
    public ReplayService replays() {
        return replays;
    }

    @Override
    public ReplayMetadataService metadata() {
        return metadata;
    }

    @Override
    public MarkerService markers() {
        return markers;
    }

    @Override
    public ContributionService contributions() {
        return contributions;
    }

    @Override
    public MetadataEditorService metadataEditor() {
        return metadataEditor;
    }

    @Override
    public ReplayEventPublisher events() {
        return events;
    }

    @Override
    public ReplayDiagnosticsService diagnostics() {
        return diagnostics;
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            shutdown.run();
        }
    }
}
