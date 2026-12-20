package dev.voldechse.replayframework.adapter.paper.capture;

import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.CaptureTarget;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.SceneObservation;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.paper.argus.Argus;
import dev.voldechse.replayframework.adapter.paper.argus.ArgusSinks;
import dev.voldechse.replayframework.adapter.paper.argus.BlockStateSink;
import dev.voldechse.replayframework.adapter.paper.argus.BossBarRegistry;
import dev.voldechse.replayframework.adapter.paper.argus.GlobalSceneSink;
import dev.voldechse.replayframework.adapter.paper.argus.SubjectStateSink;
import dev.voldechse.replayframework.adapter.paper.argus.WorldSceneSink;
import dev.voldechse.replayframework.adapter.paper.channel.ClientboundTap;
import dev.voldechse.replayframework.adapter.paper.channel.PipelineNames;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureContexts;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureDisposition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RecipientCopies;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.track.TrackSubject;
import dev.voldechse.replayframework.hook.ServerHook;
import io.netty.channel.Channel;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Capture shared by every Paper version, for all active recordings at once.
 * Session filtering remains in the core router.
 *
 * <p>Every player connection gets a {@link ClientboundTap} that sees each
 * packet object the player is sent, before it is encoded. Argus delivers the
 * scene of its eyes on the server thread, and the {@link ServerHook} what the
 * server sends around a position. Every packet passes its definition for its capture context and is
 * published through one {@link CaptureOrder}, so time, tick and sequence
 * form one order across all sources.</p>
 *
 * <p>What depends on the Minecraft version comes from {@link CaptureHooks}.</p>
 */
public final class PaperCaptureBridge implements CaptureBridge {

    private final JavaPlugin owner;
    private final CaptureHooks hooks;
    private final PacketRegistry registry;
    private final CaptureStateIndex captureState = new CaptureStateIndex();
    private final BossBarRegistry bossBars = new BossBarRegistry();
    private final CaptureOrder captureOrder;
    private final Argus argus;
    private final AtomicReference<State> state = new AtomicReference<>(State.NEW);
    private final AtomicBoolean failureReported = new AtomicBoolean();
    private final Object handlerStateLock = new Object();

    private volatile BukkitTask argusTask;
    private volatile ServerHook.Listener serverSends;
    /**
     * The connections of the players online now, which {@link #allPlayers}
     * measures coverage against. A player leaves it before the quit message
     * is sent and joins it before the join message, so neither can wait for
     * a copy that the player does not receive.
     */
    private final Set<UUID> onlineConnections = ConcurrentHashMap.newKeySet();
    private final AllPlayersDelivery allPlayers = new AllPlayersDelivery(() -> onlineConnections);
    /**
     * Tracks who is online and installs the handlers on connections that
     * opened before Paper's connection hook was watched.
     */
    private final Listener playerListener = new Listener() {
    };
    private volatile CaptureBridge.PacketSink sink;
    private volatile CaptureBridge.FailureHandler failureHandler;

    /**
     * @param owner the plugin that schedules Argus
     * @param hooks the version-specific half of capture
     */
    public PaperCaptureBridge(JavaPlugin owner, CaptureHooks hooks) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.hooks = Objects.requireNonNull(hooks, "hooks");
        this.registry = Objects.requireNonNull(hooks.registry(), "registry");
        this.captureOrder = new CaptureOrder(System::nanoTime, hooks::serverTick);
        this.argus = new Argus(
                hooks.argus(bossBars),
                new ArgusSinks(
                        new GlobalSceneSink() {
                            @Override
                            public void publish(UUID observationId, Object packet) {
                                PaperCaptureBridge.this.publishState(
                                        observationId, packet, CaptureTarget.globalScene(), Optional.empty());
                            }
                        },
                        new WorldSceneSink() {
                            @Override
                            public void publish(UUID observationId, UUID sceneId, String world, Object packet) {
                                publishObserved(observationId, sceneId, world, packet);
                            }

                            @Override
                            public void sceneClosed(UUID sceneId) {
                                captureState.removeConnection(sceneId);
                            }
                        },
                        new SubjectStateSink() {
                            @Override
                            public void presence(
                                    UUID observationId, CaptureSubject subject, boolean present) {
                                PaperCaptureBridge.this.publishPresence(observationId, subject, present);
                            }

                            @Override
                            public void state(
                                    UUID observationId, CaptureSubject subject, Object packet) {
                                PaperCaptureBridge.this.publishState(
                                        observationId, packet,
                                        CaptureTarget.subjectState(subject), Optional.empty());
                            }
                        },
                        new BlockStateSink() {
                            @Override
                            public void publish(UUID observationId, String world, Object packet) {
                                PaperCaptureBridge.this.publishState(
                                        observationId, packet,
                                        CaptureTarget.blockState(), Optional.of(Key.key(world)));
                            }
                        }),
                hooks::serverTick,
                this::fail);
    }

    /** Returns Argus, the virtual-observer source of this bridge. */
    public SceneObservation sceneObservation() {
        return argus;
    }

    @Override
    public void install(PacketSink sink, FailureHandler failureHandler) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(failureHandler, "failureHandler");

        synchronized (handlerStateLock) {
            State current = state.get();
            if (current == State.INSTALLED) {
                if (this.sink == sink && this.failureHandler == failureHandler) {
                    return;
                }
                throw new IllegalStateException("Paper capture bridge is already installed");
            }
            if (current != State.NEW) {
                throw new IllegalStateException("Paper capture bridge cannot be installed in state " + current);
            }
            this.sink = sink;
            this.failureHandler = failureHandler;
            state.set(State.INSTALLED);
        }

        try {
            seedOnlineConnections();
            installChannelHandlers();
            listenToServerSends();
            argusTask = Bukkit.getScheduler().runTaskTimer(owner, argus::tick, 1L, 1L);
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    @Override
    public void uninstall() {
        State previous;
        synchronized (handlerStateLock) {
            previous = state.getAndSet(State.UNINSTALLED);
        }
        if (previous == State.UNINSTALLED) {
            return;
        }

        // UNINSTALLED is an expected lifecycle end, not an integrity failure.
        uninstallChannelHandlers();
        silenceServerSends();
        closeArgus();
        captureState.clear();
    }

    @Override
    public boolean installed() {
        return state.get() == State.INSTALLED;
    }

    /** Allocates an exclusive checkpoint boundary in capture publication order. */
    public CheckpointEncoder.CapturePoint checkpointCapturePoint() {
        return captureOrder.barrier();
    }

    /** The boss bars the server has shown, which checkpoints read like the stream does. */
    public BossBarRegistry bossBars() {
        return bossBars;
    }

    /**
     * Captures one packet object a player is sent, on the connection's event
     * loop. Only PLAY packets of a player in the game are recorded. The
     * packet is encoded once, for the frame; its definition reads the object
     * itself.
     */
    private void capture(Channel channel, Object message) {
        // Without an active recording there is no consumer for the packet or
        // its state.
        CaptureBridge.PacketSink currentSink = sink;
        if (state.get() != State.INSTALLED || currentSink == null || !currentSink.hasActiveSinks()) {
            return;
        }
        Optional<CaptureHooks.ConnectionPlayer> player = hooks.player(channel);
        if (player.isEmpty()) {
            return;
        }
        try {
            Optional<PacketCodec.EncodedPacket> encoded = hooks.encodeSent(channel, message);
            if (encoded.isEmpty()) {
                return;
            }
            UUID connectionId = player.get().id();
            String connectionName = player.get().name();
            int packetId = encoded.get().packetId();
            PacketPayload payload = encoded.get().payload();
            PacketDescriptor descriptor = descriptor(packetId);
            ClientboundPacketDefinition<?> definition = definition(packetId);
            CaptureDecision decision = decide(definition, message);
            captureOrder.publish(point -> {
                // Context is read for discarded packets too: respawn and other
                // connection-local packets update the packet-relative state the
                // following events depend on.
                CaptureContext context = definition.captureContext(
                        message, descriptor, connectionId, captureState, point.serverTick());
                if (!decision.publishes()) {
                    return;
                }
                if (definition.worldWide()) {
                    context = context.asGlobalScene();
                }
                TrackSubject recipient = TrackSubject.player(connectionId);
                if (decision.recipientState()) {
                    // The recipient's own state, such as its health. It belongs to
                    // the recipient's state track, and to the recordings that keep
                    // the player.
                    context = context.withSubject(new CaptureSubject(recipient, connectionName));
                }
                boolean publish = true;
                if (definition.suppressesRecipientState(
                        message,
                        captureState,
                        point.serverTick(),
                        captureState.world(connectionId).orElse(null))) {
                    publish = false;
                } else if (definition.distribution().observable()) {
                    // The scene comes from the virtual observers; a connection
                    // only adds what no observer receives.
                    publish = false;
                } else if (definition.recordedFromPlayers()) {
                    // Only chat is taken from connections: one event once
                    // every online player received it.
                    publish = definition.recipientCopies().identity(message, payload)
                            .map(identity -> allPlayers.received(
                                    List.of(packetId, identity), connectionId, point.serverTick()))
                            .orElse(false);
                } else if (decision.disposition() == CaptureDisposition.SCENE) {
                    // A scene packet with no player-copy identity and no
                    // observer source is not scene data.
                    publish = false;
                }
                CaptureBridge.PacketSink publishSink = sink;
                if (publish && publishSink != null && publishSink.hasActiveSinks()) {
                    if (decision.recipientState()) {
                        publishHeld(publishSink, point, packetId, payload, context, recipient);
                    } else {
                        publishCovered(publishSink, point, packetId, payload, context, null);
                    }
                }
            });
        } catch (Throwable failure) {
            packetFailed(failure);
        }
    }

    /**
     * A packet could not be captured. The recordings running now lack it and
     * fail; the bridge stays installed, so the next recording starts from a
     * clean state. Only a failure that shows the adapter does not fit the
     * server ends the bridge.
     */
    private void packetFailed(Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        if (failure instanceof IncompatibleAdapterException) {
            fail(failure);
            return;
        }
        CaptureBridge.PacketSink current = sink;
        if (state.get() == State.INSTALLED && current != null) {
            current.abortActive(failure);
        }
    }

    private void connectionClosed(UUID connectionId) {
        onlineConnections.remove(connectionId);
        captureState.removeConnection(connectionId);
    }

    /**
     * Publishes one packet of an Argus scene. The scene is already merged, so
     * neither recipient suppression nor copy deduplication applies; the
     * packet definition still supplies the capture context.
     */
    private void publishObserved(UUID observationId, UUID sceneId, String world, Object packet) {
        CaptureBridge.PacketSink currentSink = sink;
        if (state.get() != State.INSTALLED || currentSink == null || !currentSink.hasActiveSinks()) {
            return;
        }
        Optional<PacketCodec.EncodedPacket> observed = hooks.encodeObserved(packet);
        if (observed.isEmpty()) {
            return;
        }
        PacketCodec.EncodedPacket encoded = observed.get();
        PacketDescriptor descriptor = descriptor(encoded.packetId());
        ClientboundPacketDefinition<?> definition = definition(encoded.packetId());
        // Definitions key packet-owned state by connection. A scene takes
        // the place of a connection that stays in one world.
        captureState.world(sceneId, world);
        captureOrder.publish(point -> {
            CaptureContext context = definition.captureContext(
                            packet, descriptor, sceneId, captureState, point.serverTick())
                    .observedBy(observationId);
            currentSink.accept(new CaptureBridge.CapturePacket(
                    point.captureTimeNanos(), point.serverTick(), point.sequence(),
                    PacketPhase.PLAY, encoded.packetId(), encoded.payload(), context));
        });
    }

    /**
     * Publishes one packet of a subject's or a block's state that Argus read
     * on the server thread. It belongs to the recording of the watch.
     */
    private void publishState(
            UUID observationId, Object packet, CaptureTarget target, Optional<Key> world) {
        CaptureBridge.PacketSink currentSink = sink;
        if (state.get() != State.INSTALLED || currentSink == null || !currentSink.hasActiveSinks()) {
            return;
        }
        PacketCodec.EncodedPacket encoded = hooks.encodeState(packet);
        PacketDescriptor descriptor = descriptor(encoded.packetId());
        CaptureContext context = new CaptureContext(
                descriptor.disposition(), world, Optional.empty())
                .withTarget(target)
                .observedBy(observationId);
        captureOrder.publish(point -> currentSink.accept(new CaptureBridge.CapturePacket(
                point.captureTimeNanos(), point.serverTick(), point.sequence(),
                PacketPhase.PLAY, encoded.packetId(), encoded.payload(), context)));
    }

    /** Publishes that a subject became part of a watch's recording or left it. It carries no packet. */
    private void publishPresence(UUID observationId, CaptureSubject subject, boolean present) {
        CaptureBridge.PacketSink currentSink = sink;
        if (state.get() != State.INSTALLED || currentSink == null || !currentSink.hasActiveSinks()) {
            return;
        }
        CaptureContext context = CaptureContext.presence(subject, present, observationId);
        captureOrder.publish(point -> currentSink.accept(new CaptureBridge.CapturePacket(
                point.captureTimeNanos(), point.serverTick(), point.sequence(),
                PacketPhase.PLAY, 0, PacketPayload.copyOf(new byte[0]), context)));
    }

    private void listenToServerSends() {
        ServerHook.Listener listener = new ServerHook.Listener() {
            @Override
            public void bossBar(Object bar) {
                // Kept whether a recording runs or not: a later one shows it.
                bossBars.add(bar);
            }

            @Override
            public void broadcast(Object dimension, double x, double y, double z, Object packet) {
                publishBroadcast(dimension, x, y, z, packet);
            }

            @Override
            public void destroyBlockProgress(Object level, int breakerId, Object position, int progress) {
                publishDestruction(level, breakerId, position, progress);
            }

            @Override
            public void trackedSend(Object entity, Object packet) {
                publishTrackedSound(entity, packet);
            }

            @Override
            public void particles(Object packet, Object level, Object receivers) {
                publishFrom(() -> hooks.particles(level, receivers, packet), false);
            }

            @Override
            public void explosion(Object explosion, int blocks, Object smallParticles, Object largeParticles,
                    Object blockParticles, Object sound, Object source, Object level) {
                publishFrom(() -> hooks.explosion(level, explosion, blocks, smallParticles, largeParticles,
                        blockParticles, sound, source), false);
            }

            @Override
            public void globalLevelEvent(Object level, int type, Object position, int data) {
                publishFrom(() -> hooks.globalLevelEvent(level, type, position, data), true);
            }

            @Override
            public void stateChanged(Object owner, Object position, Object state) {
                if (recordingNow()) {
                    try {
                        hooks.stateChange(owner, position, state).ifPresent(argus::stateChanged);
                    } catch (Throwable failure) {
                        packetFailed(failure);
                    }
                }
            }
        };
        ServerHook.install(listener);
        serverSends = listener;
    }

    private void silenceServerSends() {
        ServerHook.Listener listener = serverSends;
        serverSends = null;
        if (listener != null) {
            ServerHook.uninstall(listener);
        }
    }

    private void publishBroadcast(Object dimension, double x, double y, double z, Object packet) {
        if (recordingNow()) {
            try {
                publishSent(hooks.dimensionKey(dimension), x, y, z, packet, false);
            } catch (Throwable failure) {
                packetFailed(failure);
            }
        }
    }

    private void publishDestruction(Object level, int breakerId, Object position, int progress) {
        if (recordingNow()) {
            try {
                BlockPosition block = hooks.blockPosition(position);
                publishSent(hooks.levelKey(level), block.x(), block.y(), block.z(),
                        hooks.blockDestruction(breakerId, position, progress), false);
            } catch (Throwable failure) {
                packetFailed(failure);
            }
        }
    }

    /**
     * Records the sound a plugin plays on an entity through the Bukkit API,
     * which the server sends to the entity's trackers instead of broadcasting
     * it around a position.
     */
    private void publishTrackedSound(Object entity, Object packet) {
        publishFrom(() -> hooks.trackedSound(entity, packet), false);
    }

    /** Records what a hooked method sends, when it sends it to the world. */
    private void publishFrom(Supplier<Optional<CaptureHooks.Sent>> source, boolean worldWide) {
        if (recordingNow()) {
            try {
                source.get().ifPresent(sent -> publishSent(
                        sent.world(), sent.x(), sent.y(), sent.z(), sent.packet(), worldWide));
            } catch (Throwable failure) {
                packetFailed(failure);
            }
        }
    }

    private boolean recordingNow() {
        CaptureBridge.PacketSink currentSink = sink;
        return state.get() == State.INSTALLED && currentSink != null && currentSink.hasActiveSinks();
    }

    /**
     * Records one packet the server sends around a position. The hook is the
     * only source of these events: it reports each of them once, with or
     * without a player in range, and the copies players receive are dropped
     * (see {@link RecipientCopies#sentByServer()}). World and position are
     * the ones the server sends the packet around.
     */
    private void publishSent(
            String world, double x, double y, double z, Object packet, boolean worldWide) {
        PacketCodec.EncodedPacket encoded = hooks.encodeState(packet);
        PacketDescriptor descriptor = descriptor(encoded.packetId());
        if (!registry.capturedFromTraffic(PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, encoded.packetId())) {
            return;
        }
        ClientboundPacketDefinition<?> definition = definition(encoded.packetId());
        if (definition.distribution().observable()
                || !definition.recordedFromPlayers()
                || !definition.recipientCopies().fromServer()) {
            return;
        }
        CaptureContext sent = CaptureContexts.inWorld(
                new CaptureContext(descriptor.disposition(), Optional.empty(), Optional.empty()),
                Key.key(world));
        boolean wholeWorld = worldWide || definition.worldWide();
        CaptureContext context = wholeWorld ? sent.asGlobalScene() : sent;
        BlockPosition position = wholeWorld ? null : blockAt(x, y, z);
        CaptureBridge.PacketSink currentSink = sink;
        captureOrder.publish(point -> publishCovered(
                currentSink, point, encoded.packetId(), encoded.payload(), context, position));
    }

    private static BlockPosition blockAt(double x, double y, double z) {
        return new BlockPosition((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    /** Publishes a packet of a player's own state once for every recording that keeps the player. */
    private void publishHeld(
            CaptureBridge.PacketSink target,
            CheckpointEncoder.CapturePoint point,
            int packetId,
            PacketPayload payload,
            CaptureContext context,
            TrackSubject subject) {
        for (UUID observation : argus.holding(subject)) {
            target.accept(new CaptureBridge.CapturePacket(
                    point.captureTimeNanos(), point.serverTick(), point.sequence(),
                    PacketPhase.PLAY, packetId, payload, context.observedBy(observation)));
        }
    }

    /**
     * Publishes a packet no eye received, once for every watch that covers
     * it. A packet of its whole world, or one without a position, goes to
     * every watch of that world.
     */
    private void publishCovered(
            CaptureBridge.PacketSink target,
            CheckpointEncoder.CapturePoint point,
            int packetId,
            PacketPayload payload,
            CaptureContext context,
            BlockPosition position) {
        for (UUID observation : argus.covering(
                context.world().map(Key::asString).orElse(null), context.globalScene() ? null : position)) {
            target.accept(new CaptureBridge.CapturePacket(
                    point.captureTimeNanos(), point.serverTick(), point.sequence(),
                    PacketPhase.PLAY, packetId, payload, context.observedBy(observation)));
        }
    }

    /**
     * What the bridge does with one packet before it publishes anything. A
     * discarded packet still has its context read, because connection-local
     * packets such as login and respawn update the relative state of later
     * events.
     */
    static CaptureDecision decide(ClientboundPacketDefinition<?> definition, Object message) {
        CaptureDisposition disposition = definition.captureDisposition();
        boolean recipientState = disposition == CaptureDisposition.RECIPIENT_STATE
                ? definition.recipientState().describesRecipient(message)
                : disposition == CaptureDisposition.CONFIGURABLE
                        && definition.classification().playbackScope()
                                == PacketDescriptor.PlaybackScope.VIEWER_LOCAL;
        return new CaptureDecision(disposition, recipientState);
    }

    record CaptureDecision(CaptureDisposition disposition, boolean recipientState) {
        CaptureDecision {
            Objects.requireNonNull(disposition, "disposition");
        }

        boolean publishes() {
            return disposition.captures()
                    && (disposition != CaptureDisposition.RECIPIENT_STATE || recipientState);
        }
    }

    private PacketDescriptor descriptor(int packetId) {
        return registry.find(PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, packetId)
                .orElseThrow(() -> incompatible(
                        "clientbound packet is not in the verified registry: PLAY:" + packetId, null));
    }

    private ClientboundPacketDefinition<?> definition(int packetId) {
        return hooks.definitions().find(packetId)
                .orElseThrow(() -> incompatible("PLAY packet has no definition for ID " + packetId, null));
    }

    /** Stops the eyes on the server thread, where the server registered them. */
    private void closeArgus() {
        BukkitTask task = argusTask;
        argusTask = null;
        if (task != null) {
            task.cancel();
        }
        if (Bukkit.isPrimaryThread()) {
            argus.close();
        } else if (owner.isEnabled()) {
            Bukkit.getScheduler().runTask(owner, argus::close);
        }
    }

    /**
     * Installs the clientbound and the serverbound tap on every player
     * connection, present and future. None of them changes, drops or delays
     * a packet.
     *
     * <p>Three paths cover every connection: the players online now, the
     * connections Paper opens from now on, and every player who joins. The
     * last catches connections that opened before the hook was watched but
     * were still logging in, such as clients reconnecting while the server
     * starts. Installing twice on one channel does nothing.</p>
     */
    private void installChannelHandlers() {
        hooks.watchConnections(this::installChannelHandlers);
        Bukkit.getPluginManager().registerEvent(
                PlayerJoinEvent.class, playerListener, EventPriority.MONITOR,
                (listener, event) -> {
                    Player player = ((PlayerJoinEvent) event).getPlayer();
                    onlineConnections.add(player.getUniqueId());
                    seedConnection(player);
                    installChannelHandlers(player);
                },
                owner, false);
        Bukkit.getPluginManager().registerEvent(
                PlayerQuitEvent.class, playerListener, EventPriority.MONITOR,
                (listener, event) -> onlineConnections.remove(
                        ((PlayerQuitEvent) event).getPlayer().getUniqueId()),
                owner, false);
        Bukkit.getPluginManager().registerEvent(
                PlayerChangedWorldEvent.class, playerListener, EventPriority.MONITOR,
                (listener, event) -> seedConnection(((PlayerChangedWorldEvent) event).getPlayer()),
                owner, false);
        for (Player player : Bukkit.getOnlinePlayers()) {
            installChannelHandlers(player);
        }
    }

    private void installChannelHandlers(Player player) {
        try {
            Channel channel = hooks.channel(player);
            channel.eventLoop().execute(() -> installChannelHandlers(channel));
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    private void installChannelHandlers(Channel channel) {
        try {
            ClientboundTap.install(channel.pipeline(), new ClientboundTap(
                    hooks::unbundle,
                    message -> capture(channel, message),
                    () -> hooks.player(channel).ifPresent(player -> connectionClosed(player.id())),
                    this::fail));
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    private void uninstallChannelHandlers() {
        hooks.stopWatchingConnections();
        HandlerList.unregisterAll(playerListener);
        onlineConnections.clear();
        try {
            for (Player player : Bukkit.getOnlinePlayers()) {
                Channel channel = hooks.channel(player);
                channel.eventLoop().execute(() -> {
                    try {
                        if (channel.pipeline().get(PipelineNames.CLIENTBOUND_TAP) != null) {
                            channel.pipeline().remove(PipelineNames.CLIENTBOUND_TAP);
                        }
                    } catch (Throwable ignored) {
                        // Handlers left on closing connections pass every packet through.
                    }
                });
            }
        } catch (Throwable ignored) {
            // Handlers left on closing connections pass every packet through.
        }
    }

    /**
     * Seeds the world of one connection. A connection learns it from packets
     * only while a recording is active, so a player who joins or changes world
     * before one starts has none.
     */
    private void seedConnection(Player player) {
        captureState.world(player.getUniqueId(), player.getWorld().getKey().toString());
    }

    /** Seeds context for connections already online when capture is installed. */
    private void seedOnlineConnections() {
        if (!Bukkit.isPrimaryThread()) {
            throw incompatible("Paper capture must be installed on the server thread", null);
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            onlineConnections.add(player.getUniqueId());
            seedConnection(player);
        }
    }

    private void fail(Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        synchronized (handlerStateLock) {
            State current = state.get();
            if (current == State.FAILED || current == State.UNINSTALLED) {
                return;
            }
            // FAILED means a capture-integrity invariant was lost. Active
            // recordings must observe this and cannot continue as available.
            state.set(State.FAILED);
        }

        uninstallChannelHandlers();
        silenceServerSends();
        closeArgus();
        captureState.clear();

        if (failureReported.compareAndSet(false, true)) {
            CaptureBridge.FailureHandler currentFailureHandler = failureHandler;
            if (currentFailureHandler != null) {
                try {
                    currentFailureHandler.onFailure(failure);
                } catch (Throwable ignored) {
                    // A diagnostic failure handler must not escape a callback.
                }
            }
        }
    }

    private static IncompatibleAdapterException incompatible(String message, Throwable cause) {
        return cause == null
                ? new IncompatibleAdapterException(message)
                : new IncompatibleAdapterException(message, cause);
    }

    /** Whether capture is trusted, failed or shut down. */
    private enum State {
        /** No connection handler is installed. */
        NEW,
        /** The connection handlers and Argus are active. */
        INSTALLED,
        /** Capture integrity failed; active recordings must fail. */
        FAILED,
        /** Expected terminal lifecycle state after uninstall. */
        UNINSTALLED
    }
}
