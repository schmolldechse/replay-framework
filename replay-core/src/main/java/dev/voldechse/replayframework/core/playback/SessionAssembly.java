package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.playback.ViewerPlacementException;
import dev.voldechse.replayframework.api.replay.CorruptReplayException;
import dev.voldechse.replayframework.adapter.PlaybackBridge;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.playback.ObserverAnchor;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.adapter.playback.ViewerInteractions;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher.PlaybackDiagnostic;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.playback.ObserverPlacement;
import dev.voldechse.replayframework.api.playback.PlaybackRequest;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.api.playback.RecordedWorld;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.playback.buffer.PlaybackBuffer;
import dev.voldechse.replayframework.core.playback.cache.MemoryBudget;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackMetricsRecorder;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.WorldTrack;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * Builds one playback session from a verified replay, step by step: open the
 * scene tracks, open the adapter's bridge, build the timeline, wire up state
 * tracks and interactions, place the viewer and pick the world it watches,
 * and register the session.
 *
 * <p>One assembly builds one session and owns what it opened until the
 * session takes it over. When a step fails, {@link #closeAfterFailure()}
 * closes everything opened so far.</p>
 */
final class SessionAssembly {

    private static final System.Logger LOGGER = System.getLogger(SessionAssembly.class.getName());

    private final Services services;
    private final PlaybackSessionId sessionId;
    private final UUID viewerId;
    private final PlaybackRequest request;
    private final PlaybackTimeline.Listener listener;
    private final CompletableFuture<ReplayEventPublisher.PlaybackCompleted> completion;
    private final PlaybackMetricsRecorder metrics;
    /** The session's measurements and memory budget, shared by the buffers of all its tracks. */
    private final PlaybackBuffer.Shared shared;

    private volatile List<PlaybackBuffer> buffers = List.of();
    private volatile PlaybackBridge bridge;
    private volatile SceneTracks scene;
    private volatile PlaybackTimeline timeline;
    private volatile SubjectStateTracks subjectTracks;
    private volatile BlockStateTracks blockTracks;
    private volatile ViewerDimensions dimensions;

    SessionAssembly(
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
        this.shared = new PlaybackBuffer.Shared(metrics, new MemoryBudget(request.bufferOptions().memoryBudgetBytes()));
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
                    dev.voldechse.replayframework.api.playback.PlaybackEndReason reason,
                    Throwable failure) {
                if (logOnClose) {
                    LOGGER.log(System.Logger.Level.INFO, metrics.summary());
                }
                delegate.onCompleted(snapshot, reason, failure);
            }
        };
    }

    /** Builds and registers the session for a verified replay. */
    CompletionStage<PlaybackSession> assemble(ReplayArtifactReader.VerifiedReplay verified) {
        ReplayManifest manifest = verified.manifest();
        return prepareScene(verified)
                .thenCompose(prepared -> {
                    SceneParts parts = openScene(manifest, prepared);
                    openBridge();
                    dimensions = new ViewerDimensions(
                            ViewerDimensions.recordedWorlds(manifest), () -> request.viewer().getWorld());
                    scene = new SceneTracks(
                            parts.global(), parts.worlds(), parts.barriers(), manifest.durationNanos(), bridge);
                    buildTimeline(manifest, parts.barriers());
                    wireStateAndInteractions(verified, parts.barriers());
                    return placeViewer(parts);
                })
                .thenCompose(ignored -> timeline.prepare())
                .thenApply(this::register);
    }

    /** Closes what this assembly opened; for a session that failed to open. */
    void closeAfterFailure() {
        PlaybackTimeline currentTimeline = timeline;
        if (currentTimeline != null) {
            currentTimeline.closeAsync().exceptionally(ignored -> null);
            return;
        }
        buffers.forEach(PlaybackBuffer::close);
        SubjectStateTracks currentSubjects = subjectTracks;
        if (currentSubjects != null) {
            currentSubjects.close();
        }
        BlockStateTracks currentBlocks = blockTracks;
        if (currentBlocks != null) {
            currentBlocks.close();
        }
        PlaybackBridge currentBridge = bridge;
        if (currentBridge != null) {
            currentBridge.close();
        }
    }

    /**
     * Prepares the tracks with the scene role, all before any is opened. State
     * tracks are read only when a subject's state is asked for.
     */
    private CompletionStage<List<TrackOpener.PreparedTrack>> prepareScene(
            ReplayArtifactReader.VerifiedReplay verified) {
        List<CompletableFuture<TrackOpener.PreparedTrack>> preparing = verified.manifest().tracks().stream()
                .filter(track -> track instanceof GlobalTrack || track instanceof WorldTrack)
                .map(track -> services.opener().prepare(verified, track).toCompletableFuture())
                .toList();
        return CompletableFuture.allOf(preparing.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> preparing.stream().map(CompletableFuture::join).toList());
    }

    /** Opens the prepared scene tracks: the global track and one per world. */
    private SceneParts openScene(ReplayManifest manifest, List<TrackOpener.PreparedTrack> prepared) {
        TrackOpener.PreparedTrack globalTrack = prepared.stream()
                .filter(SessionAssembly::isGlobal)
                .findFirst()
                .orElseThrow(() -> corrupt("replay has no global track"));
        MergedTrackData.Track global = null;
        Map<String, MergedTrackData.Track> worlds = new LinkedHashMap<>();
        List<PlaybackBuffer> opened = new ArrayList<>(prepared.size());
        for (TrackOpener.PreparedTrack track : prepared) {
            TrackOpener.OpenedTrack open = services.opener().open(track, request.bufferOptions(), shared);
            opened.add(open.buffer());
            if (isGlobal(track)) {
                global = open.data();
            } else if (track.track() instanceof WorldTrack world) {
                worlds.put(world.world(), open.data());
            } else {
                throw corrupt("scene track is neither global nor a world track");
            }
        }
        buffers = List.copyOf(opened);
        BarrierTimeline barriers = manifest.barriers().isEmpty()
                ? BarrierTimeline.from(globalTrack.index())
                : manifest.barriers();
        return new SceneParts(global, worlds, barriers);
    }

    /** Opens the adapter's bridge for the viewer, bound to this session's identities. */
    private void openBridge() {
        bridge = Objects.requireNonNull(
                services.adapter().openPlayback(
                        request.viewer(), new PlaybackIdentityContext(viewerId, sessionId.value())),
                "adapter.openPlayback result");
        PlaybackBridge opened = bridge;
        metrics.outbound(() -> opened.outboundBacklog().operations());
    }

    private void buildTimeline(ReplayManifest manifest, BarrierTimeline barriers) {
        PlaybackTimeline built = new PlaybackTimeline(
                Duration.ofNanos(manifest.durationNanos()),
                barriers,
                scene.timeline(),
                bridge,
                request.bufferOptions(),
                services.commandExecutor(),
                System::nanoTime,
                listener,
                metrics);
        bridge.setFailureHandler(built::failFromBridge);
        timeline = built;
    }

    /** Opens state tracks on demand and reports the viewer's clicks on the replay. */
    private void wireStateAndInteractions(ReplayArtifactReader.VerifiedReplay verified, BarrierTimeline barriers) {
        java.util.function.Function<TrackSpec, CompletionStage<MergedTrackData.Track>> opener =
                track -> services.opener().open(verified, track, request.bufferOptions(), shared)
                        .thenApply(TrackOpener.OpenedTrack::data);
        SubjectStateTracks subjects = new SubjectStateTracks(
                verified.manifest().tracks(), barriers, verified.manifest().durationNanos(), bridge, opener);
        BlockStateTracks containers = new BlockStateTracks(
                verified.manifest().tracks(), barriers, verified.manifest().durationNanos(), bridge, opener);
        subjectTracks = subjects;
        blockTracks = containers;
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
     * Places the viewer by the initial checkpoint, lets the timeline play the
     * recorded world the viewer was placed for, and isolates the viewer from
     * the live world. The viewer's world is checked against that recorded
     * world before the viewer moves, so no scene reaches a client of another
     * dimension.
     */
    private CompletionStage<Void> placeViewer(SceneParts parts) {
        BarrierTimeline.Barrier initialBarrier = parts.barriers()
                .seekFloor(Duration.ZERO)
                .orElseThrow(() -> corrupt("replay has no initial checkpoint"));
        return scene.all().checkpointFrames(initialBarrier)
                .thenCompose(this::placeObserver)
                .thenRun(bridge::activateReplayIsolation);
    }

    private CompletionStage<Void> placeObserver(List<RawPacketFrame> initialFrames) {
        if (dimensions.all().isEmpty()) {
            return CompletableFuture.failedFuture(new CorruptReplayException("replay contains no recorded world", null));
        }
        ObserverPlacement placement = request.observerPlacement().orElseGet(
                () -> ObserverPlacement.automatic(request.viewer().getWorld()));
        if (placement instanceof ObserverPlacement.Fixed fixed) {
            return placeFixed(fixed);
        }
        if (placement instanceof ObserverPlacement.Automatic automatic) {
            return placeAutomatic(automatic, initialFrames);
        }
        return CompletableFuture.failedFuture(
                new IllegalStateException("Unsupported observer placement"));
    }

    /** The viewer stands where the integration says; the first recorded world that fits it is shown. */
    private CompletionStage<Void> placeFixed(ObserverPlacement.Fixed fixed) {
        Location target = fixed.target();
        World world = target.getWorld();
        RecordedWorld shown = dimensions.all().stream()
                .filter(recorded -> recorded.fits(world))
                .findFirst()
                .orElse(null);
        if (shown == null) {
            return CompletableFuture.failedFuture(new ViewerPlacementException(
                    "no recorded world of the replay fits " + world.getName() + " (y " + world.getMinHeight()
                            + ".." + (world.getMaxHeight() - 1) + ")"));
        }
        return services.observerPlacement().place(request.viewer(), List.of(target))
                .thenRun(() -> showWorld(shown));
    }

    /**
     * The viewer watches the recorded world of the best anchor, in a world the
     * placement supplies for it; only anchors of that world are candidates.
     */
    private CompletionStage<Void> placeAutomatic(
            ObserverPlacement.Automatic automatic,
            List<RawPacketFrame> initialFrames) {
        List<ObserverAnchor> anchors = bridge.observerAnchors(initialFrames);
        if (anchors.isEmpty()) {
            return CompletableFuture.failedFuture(new ViewerPlacementException(
                    "Replay contains no safe observer anchor"));
        }
        Optional<String> anchorWorld = anchors.get(0).world();
        RecordedWorld shown = anchorWorld.flatMap(dimensions::find)
                .orElseGet(() -> dimensions.all().iterator().next());
        List<ObserverAnchor> inWorld = anchors.stream()
                .filter(anchor -> anchor.world().equals(anchorWorld))
                .toList();
        CompletionStage<World> supplied;
        try {
            supplied = Objects.requireNonNull(automatic.worlds().worldFor(shown), "ViewerWorlds result");
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
        return supplied.thenCompose(world -> {
            ViewerDimensions.requireFits(shown, Objects.requireNonNull(world, "viewer world"));
            List<Location> candidates = new ArrayList<>(inWorld.size() * 2);
            for (ObserverAnchor anchor : inWorld) {
                candidates.add(new Location(
                        world, anchor.x(), anchor.y() + 2.5D, anchor.z(),
                        anchor.yaw(), anchor.pitch()));
                candidates.add(new Location(
                        world, anchor.x(), anchor.y(), anchor.z(),
                        anchor.yaw(), anchor.pitch()));
            }
            return services.observerPlacement().place(request.viewer(), List.copyOf(candidates));
        }).thenRun(() -> showWorld(shown));
    }

    /** Plays the recorded world the viewer was placed for. */
    private void showWorld(RecordedWorld shown) {
        bridge.viewWorld(shown.key().asString());
        scene.view(shown.key().asString());
    }

    /** Hands everything over to the session and registers it. */
    private PlaybackSession register(PlaybackSnapshot snapshot) {
        if (snapshot.status() != PlaybackStatus.PAUSED || !snapshot.position().isZero()) {
            throw new IllegalStateException("initial playback view is not paused at zero");
        }
        DefaultPlaybackSession session = new DefaultPlaybackSession(
                sessionId,
                request.replayId(),
                viewerId,
                timeline,
                services.coordinator(),
                subjectTracks, blockTracks,
                scene,
                dimensions,
                metrics,
                completion);
        services.coordinator().register(session);
        services.diagnostics().playbackStarted(session);
        return session;
    }

    private static boolean isGlobal(TrackOpener.PreparedTrack track) {
        return track.track() instanceof GlobalTrack;
    }

    private static CompletionException corrupt(String message) {
        return new CompletionException(new CorruptReplayArtifactException(message));
    }

    /**
     * The opened scene tracks.
     *
     * @param global the track that applies in every world
     * @param worlds the track of each world, in manifest order
     * @param barriers the shared barrier timeline the session seeks on
     */
    private record SceneParts(
            MergedTrackData.Track global, Map<String, MergedTrackData.Track> worlds, BarrierTimeline barriers) {
    }

    /**
     * What every assembly of one playback service shares.
     *
     * @param adapter opens the viewer's bridge
     * @param opener opens the tracks
     * @param commandExecutor runs the timeline's commands
     * @param coordinator registers the session
     * @param eventDispatcher reports the viewer's interactions
     * @param diagnostics records the started session
     * @param observerPlacement places the viewer
     * @param diagnosticsSettings thresholds of the stall monitor
     */
    record Services(
            ReplayAdapter adapter,
            TrackOpener opener,
            Executor commandExecutor,
            PlaybackCoordinator coordinator,
            PlaybackEventDispatcher eventDispatcher,
            ReplayDiagnostics diagnostics,
            ObserverPlacementService observerPlacement,
            PlaybackDiagnosticsSettings diagnosticsSettings) {
        Services {
            Objects.requireNonNull(diagnosticsSettings, "diagnosticsSettings");
            Objects.requireNonNull(adapter, "adapter");
            Objects.requireNonNull(opener, "opener");
            Objects.requireNonNull(commandExecutor, "commandExecutor");
            Objects.requireNonNull(coordinator, "coordinator");
            Objects.requireNonNull(eventDispatcher, "eventDispatcher");
            Objects.requireNonNull(diagnostics, "diagnostics");
            Objects.requireNonNull(observerPlacement, "observerPlacement");
        }
    }
}
