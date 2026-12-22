package dev.voldechse.replayframework.core.playback.session;

import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.adapter.playback.scene.ObserverAnchor;
import dev.voldechse.replayframework.adapter.playback.viewer.ViewerInteractions;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher.PlaybackDiagnostic;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.playback.ObserverPlacement;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackRequest;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.api.playback.RecordedWorld;
import dev.voldechse.replayframework.api.playback.ViewerPlacementException;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.async.Owner;
import dev.voldechse.replayframework.core.async.OwnerThread;
import dev.voldechse.replayframework.core.async.Parallel;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.playback.buffer.MemoryBudget;
import dev.voldechse.replayframework.core.playback.buffer.PlaybackBuffer;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackMetricsRecorder;
import dev.voldechse.replayframework.core.playback.state.ContainerStates;
import dev.voldechse.replayframework.core.playback.state.StateTracks;
import dev.voldechse.replayframework.core.playback.state.SubjectStates;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackTimeline;
import dev.voldechse.replayframework.core.playback.track.BufferedTrack;
import dev.voldechse.replayframework.core.playback.track.SceneTracks;
import dev.voldechse.replayframework.core.playback.track.TrackOpener;
import dev.voldechse.replayframework.core.playback.track.TrackReader;
import dev.voldechse.replayframework.core.playback.viewer.ObserverPlacementService;
import dev.voldechse.replayframework.core.playback.viewer.ViewerDimensions;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackType;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.TerrainTrack;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * Builds one playback session from a verified replay, step by step: open the
 * scene tracks and the adapter's bridge, wire up the timeline, the states and
 * the interactions, place the viewer and pick the world it watches, and show
 * the scene at the beginning.
 *
 * <p>One assembly builds one session and owns what it opened until the
 * session takes it over. When a step fails, {@link #closeAfterFailure()}
 * closes what was opened so far. Building blocks.</p>
 */
public final class SessionAssembly {

    private static final System.Logger LOGGER = System.getLogger(SessionAssembly.class.getName());

    private final Services services;
    private final PlaybackSessionId sessionId;
    private final UUID viewerId;
    private final PlaybackRequest request;
    private final PlaybackTimeline.Listener listener;
    private final CompletableFuture<ReplayEventPublisher.PlaybackCompleted> completion;
    private final PlaybackMetricsRecorder metrics;
    private final Owner owner;
    private PlaybackBridge bridge;
    private PlaybackTimeline timeline;

    public SessionAssembly(
            Services services,
            PlaybackSessionId sessionId,
            UUID viewerId,
            PlaybackRequest request,
            PlaybackTimeline.Listener listener,
            CompletableFuture<ReplayEventPublisher.PlaybackCompleted> completion) {
        this.completion = Objects.requireNonNull(completion, "completion");
        this.services = Objects.requireNonNull(services, "services");
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId");
        this.viewerId = Objects.requireNonNull(viewerId, "viewerId");
        this.request = Objects.requireNonNull(request, "request");
        this.metrics = new PlaybackMetricsRecorder(
                sessionId.value().toString(), services.diagnosticsSettings(), System::nanoTime, this::alert);
        this.owner = new OwnerThread("replay-playback-" + sessionId.value(), services.executor());
        this.listener = measured(Objects.requireNonNull(listener, "listener"));
    }

    /** Reports what crossed a threshold as a framework event, and to the log when {@code logAlerts} is on. */
    private void alert(PlaybackDiagnostic.Kind kind, Duration duration) {
        if (services.diagnosticsSettings().logAlerts()) {
            LOGGER.log(System.Logger.Level.WARNING, "playback {0} of replay {1}: {2} after {3} ms",
                    sessionId.value(), request.replayId().value(), kind, duration.toMillis());
        }
        services.eventDispatcher().diagnostic(sessionId, request.replayId(), viewerId, kind, duration);
    }

    /** Lets the measurements see every status change, and logs the summary on close. */
    private PlaybackTimeline.Listener measured(PlaybackTimeline.Listener delegate) {
        boolean logOnClose = services.diagnosticsSettings().logOnClose();
        return new PlaybackTimeline.Listener() {
            @Override
            public void onStatusChanged(PlaybackStatus previous, PlaybackStatus current, PlaybackSnapshot snapshot) {
                metrics.statusChanged(previous, current);
                delegate.onStatusChanged(previous, current, snapshot);
            }

            @Override
            public void onSpeedChanged(PlaybackSpeed previous, PlaybackSpeed current, PlaybackSnapshot snapshot) {
                delegate.onSpeedChanged(previous, current, snapshot);
            }

            @Override
            public void onSeeked(Duration requestedPosition, PlaybackSnapshot snapshot) {
                delegate.onSeeked(requestedPosition, snapshot);
            }

            @Override
            public void onBufferChanged(PlaybackSnapshot snapshot) {
                delegate.onBufferChanged(snapshot);
            }

            @Override
            public void onCompleted(
                    PlaybackSnapshot snapshot,
                    PlaybackEndReason reason,
                    Throwable failure) {
                if (logOnClose) {
                    LOGGER.log(System.Logger.Level.INFO, metrics.summary());
                }
                delegate.onCompleted(snapshot, reason, failure);
            }
        };
    }

    /** Builds and registers the session for a verified replay. */
    public PlaybackSession assemble(ReplayArtifactReader.VerifiedReplay replay) throws IOException {
        ReplayManifest manifest = replay.manifest();
        Map<TrackKey, TrackReader> tracks = openSceneTracks(replay);
        bridge = Objects.requireNonNull(
                services.adapter().openPlayback(
                        request.viewer(), new PlaybackIdentityContext(viewerId, sessionId.value())),
                "adapter.openPlayback result");
        PlaybackBridge opened = bridge;
        metrics.outbound(() -> opened.outboundBacklog().operations());
        SceneTracks scene = sceneTracks(manifest, tracks);
        ViewerDimensions dimensions = new ViewerDimensions(
                ViewerDimensions.recordedWorlds(manifest), () -> request.viewer().getWorld());
        StateTracks.Opener opener = track -> services.opener().open(replay, track);
        SubjectStates subjects = new SubjectStates(manifest, bridge, opener);
        ContainerStates containers = new ContainerStates(manifest, bridge, opener);
        timeline = new PlaybackTimeline(
                Duration.ofNanos(manifest.durationNanos()),
                manifest.barriers(),
                scene.played(),
                bridge,
                () -> {
                    subjects.close();
                    containers.close();
                },
                request.bufferOptions(),
                owner,
                services.executor(),
                System::nanoTime,
                listener,
                metrics);
        bridge.setFailureHandler(timeline::failFromBridge);
        reportInteractions(subjects);
        RecordedWorld shown = placeViewer(dimensions, scene);
        bridge.viewWorld(shown.key().asString());
        scene.view(shown.key().asString());
        bridge.activateReplayIsolation();
        // From here on the scene belongs to the thread of the playback.
        Background.await(timeline.prepare());
        DefaultPlaybackSession session = new DefaultPlaybackSession(
                sessionId,
                request.replayId(),
                viewerId,
                timeline,
                new SessionScene(request.replayId(), dimensions, scene, subjects, containers, services.executor()),
                metrics,
                completion);
        services.coordinator().register(session);
        services.diagnostics().playbackStarted(session);
        return session;
    }

    /** Closes what this assembly opened; for a session that failed to open. */
    public void closeAfterFailure() {
        if (timeline != null) {
            timeline.close(PlaybackEndReason.CLOSED);
        } else if (bridge != null) {
            bridge.close();
        }
    }

    /** Opens the tracks the viewer is shown; states are read from theirs only when somebody asks. */
    private Map<TrackKey, TrackReader> openSceneTracks(ReplayArtifactReader.VerifiedReplay replay) throws IOException {
        List<TrackSpec> tracks = replay.manifest().tracks().stream()
                .filter(track -> track.type().content() == TrackType.Content.SCENE)
                .toList();
        Map<TrackKey, TrackReader> opened = new HashMap<>();
        for (TrackReader reader : Parallel.map(tracks, request.bufferOptions().maxParallelFetches(),
                track -> services.opener().open(replay, track))) {
            opened.put(reader.track().key(), reader);
        }
        return opened;
    }

    private SceneTracks sceneTracks(ReplayManifest manifest, Map<TrackKey, TrackReader> tracks) {
        Map<String, SceneTracks.World> worlds = new LinkedHashMap<>();
        for (TrackSpec track : manifest.tracks()) {
            if (track instanceof WorldTrack world) {
                worlds.put(world.world(), new SceneTracks.World(
                        tracks.get(world.key()),
                        Optional.ofNullable(tracks.get(TerrainTrack.key(world.world())))));
            }
        }
        // All tracks of the session share its measurements and its memory.
        PlaybackBufferOptions options = request.bufferOptions();
        PlaybackBuffer.Shared shared =
                new PlaybackBuffer.Shared(metrics, new MemoryBudget(options.memoryBudgetBytes()));
        return new SceneTracks(
                tracks.get(GlobalTrack.KEY), worlds, manifest.barriers(), manifest.durationNanos(), bridge,
                reader -> new BufferedTrack(reader, manifest.durationNanos(), options, shared, owner));
    }

    /** Reports the viewer's clicks on the replay. */
    private void reportInteractions(SubjectStates subjects) {
        PlaybackEventDispatcher events = services.eventDispatcher();
        bridge.setInteractionHandler(interaction -> events.entityInteracted(
                sessionId, request.replayId(), viewerId,
                new ViewerInteractions.EntityInteraction(
                        subjects.withSubject(interaction.entity()),
                        interaction.attack(),
                        interaction.hand())));
        bridge.setBlockInteractionHandler(interaction -> events.blockInteracted(
                sessionId, request.replayId(), viewerId, interaction));
    }

    /**
     * Places the viewer where the replay first shows something. The viewer's
     * world is checked against the recorded world before the viewer moves, so
     * no scene reaches a client of another dimension.
     *
     * @return the recorded world the viewer was placed for
     */
    private RecordedWorld placeViewer(ViewerDimensions dimensions, SceneTracks scene) throws IOException {
        if (dimensions.all().isEmpty()) {
            throw new ViewerPlacementException(
                    "the replay shows no world: nobody was there while it was recorded");
        }
        ObserverPlacement placement = request.observerPlacement().orElseGet(
                () -> ObserverPlacement.automatic(request.viewer().getWorld()));
        return switch (placement) {
            case ObserverPlacement.Fixed fixed -> placeFixed(fixed, dimensions);
            case ObserverPlacement.Automatic automatic ->
                    placeAutomatic(automatic, dimensions, scene.firstAnchors());
        };
    }

    /** The viewer stands where the integration says; the first recorded world that fits it is shown. */
    private RecordedWorld placeFixed(ObserverPlacement.Fixed fixed, ViewerDimensions dimensions) throws IOException {
        Location target = fixed.target();
        World world = target.getWorld();
        RecordedWorld shown = dimensions.all().stream()
                .filter(recorded -> recorded.fits(world))
                .findFirst()
                .orElseThrow(() -> new ViewerPlacementException(
                        "no recorded world of the replay fits " + world.getName() + " (y " + world.getMinHeight()
                                + ".." + (world.getMaxHeight() - 1) + ")"));
        Background.await(services.observerPlacement().place(request.viewer(), List.of(target)));
        return shown;
    }

    /**
     * The viewer watches the recorded world of the best anchor, in a world the
     * placement supplies for it; only anchors of that world are candidates.
     */
    private RecordedWorld placeAutomatic(
            ObserverPlacement.Automatic automatic,
            ViewerDimensions dimensions,
            List<ObserverAnchor> anchors) throws IOException {
        if (anchors.isEmpty()) {
            throw new ViewerPlacementException("Replay contains no safe observer anchor");
        }
        String anchorWorld = anchors.getFirst().world();
        RecordedWorld shown = dimensions.find(anchorWorld).orElseThrow();
        World world = Objects.requireNonNull(Background.await(Objects.requireNonNull(
                automatic.worlds().worldFor(shown), "ViewerWorlds result")), "viewer world");
        ViewerDimensions.requireFits(shown, world);
        List<Location> candidates = new ArrayList<>();
        for (ObserverAnchor anchor : anchors) {
            if (anchor.world().equals(anchorWorld)) {
                candidates.add(new Location(
                        world, anchor.x(), anchor.y() + 2.5D, anchor.z(), anchor.yaw(), anchor.pitch()));
                candidates.add(new Location(
                        world, anchor.x(), anchor.y(), anchor.z(), anchor.yaw(), anchor.pitch()));
            }
        }
        Background.await(services.observerPlacement().place(request.viewer(), List.copyOf(candidates)));
        return shown;
    }

    /**
     * What every assembly of one playback service shares.
     *
     * @param adapter opens the viewer's bridge
     * @param opener opens the tracks
     * @param executor runs what blocks
     * @param coordinator registers the session
     * @param eventDispatcher reports the viewer's interactions
     * @param diagnostics records the started session
     * @param observerPlacement places the viewer
     * @param diagnosticsSettings thresholds of the stall monitor
     */
    public record Services(
            ReplayAdapter adapter,
            TrackOpener opener,
            Executor executor,
            PlaybackCoordinator coordinator,
            PlaybackEventDispatcher eventDispatcher,
            ReplayDiagnostics diagnostics,
            ObserverPlacementService observerPlacement,
            PlaybackDiagnosticsSettings diagnosticsSettings) {
        public Services {
            Objects.requireNonNull(diagnosticsSettings, "diagnosticsSettings");
            Objects.requireNonNull(adapter, "adapter");
            Objects.requireNonNull(opener, "opener");
            Objects.requireNonNull(executor, "executor");
            Objects.requireNonNull(coordinator, "coordinator");
            Objects.requireNonNull(eventDispatcher, "eventDispatcher");
            Objects.requireNonNull(diagnostics, "diagnostics");
            Objects.requireNonNull(observerPlacement, "observerPlacement");
        }
    }
}
