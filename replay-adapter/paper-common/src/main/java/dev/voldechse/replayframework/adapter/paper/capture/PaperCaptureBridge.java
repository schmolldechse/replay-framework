package dev.voldechse.replayframework.adapter.paper.capture;

import dev.voldechse.replayframework.adapter.CaptureAnchor;
import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.CaptureDelivery;
import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.SceneObservation;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.paper.argus.Argus;
import dev.voldechse.replayframework.adapter.paper.argus.ArgusPublisher;
import dev.voldechse.replayframework.adapter.paper.argus.PlayerAnchor;
import dev.voldechse.replayframework.adapter.paper.channel.ClientboundTap;
import dev.voldechse.replayframework.adapter.paper.channel.PipelineNames;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureDisposition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDelivery;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.track.TrackSubject;
import io.netty.channel.Channel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Capture shared by every Paper version, for all active recordings at once.
 * Session filtering remains in the core router.
 *
 * <p>Every player connection gets a {@link ClientboundTap} that sees each
 * packet object the player is sent, before it is encoded. Argus delivers the
 * scene of its eyes on the server thread, and {@link ServerSends} what the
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
    private final CaptureOrder captureOrder;
    private final Argus argus;
    private final DeliveryAggregator deliveryAggregator;
    private final AtomicReference<State> state = new AtomicReference<>(State.NEW);
    private final AtomicBoolean failureReported = new AtomicBoolean();
    private final Object handlerStateLock = new Object();

    private volatile BukkitTask argusTask;
    /** Absent when the server could not be hooked. */
    private volatile ServerSends serverSends;
    /**
     * Seeds the packet-relative connection state from the player when it joins
     * or changes its world, while no recording has to be active yet. Also
     * installs the handlers on connections that opened before Paper's
     * connection hook was watched.
     */
    private final Listener connectionListener = new Listener() {
        @EventHandler(priority = EventPriority.MONITOR)
        public void onJoin(PlayerJoinEvent event) {
            seedConnection(event.getPlayer());
            installChannelHandlers(event.getPlayer());
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onChangedWorld(PlayerChangedWorldEvent event) {
            seedConnection(event.getPlayer());
        }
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
                hooks.argus(),
                new ArgusPublisher() {
                    @Override
                    public void publish(UUID observationId, UUID sceneId, String world, Object packet) {
                        publishObserved(observationId, sceneId, world, packet);
                    }

                    @Override
                    public void publishState(UUID observationId, CaptureSubject subject, Object packet) {
                        PaperCaptureBridge.this.publishState(
                                observationId, packet, context -> context.withSubject(subject), Optional.empty());
                    }

                    @Override
                    public void publishBlockState(UUID observationId, String world, Object packet) {
                        PaperCaptureBridge.this.publishState(
                                observationId, packet, CaptureContext::asBlockState, Optional.of(Key.key(world)));
                    }

                    @Override
                    public void sceneClosed(UUID sceneId) {
                        captureState.removeConnection(sceneId);
                    }
                },
                hooks::serverTick,
                this::fail);
        this.deliveryAggregator = new DeliveryAggregator(
                () -> argus.onlinePlayers(),
                this::anchorFor);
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
            argusTask = Bukkit.getScheduler().runTaskTimer(owner, this::tickCapture, 1L, 1L);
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
        deliveryAggregator.clear();
        captureState.clear();
    }

    @Override
    public boolean installed() {
        return state.get() == State.INSTALLED;
    }

    /** Allocates an exclusive checkpoint boundary in capture publication order. */
    public CheckpointEncoder.CapturePoint checkpointCapturePoint() {
        return captureOrder.barrierAfter(publications -> {
            for (DeliveryAggregator.PreparedPacket prepared
                    : deliveryAggregator.flushAll(hooks.serverTick())) {
                publications.publish(point -> deliverCurrent(point, prepared));
            }
        });
    }

    private void tickCapture() {
        flushDelivery();
        argus.tick();
    }

    private void flushDelivery() {
        List<DeliveryAggregator.PreparedPacket> prepared =
                deliveryAggregator.flush(hooks.serverTick());
        if (prepared.isEmpty()) {
            return;
        }
        captureOrder.exclusive(publications -> {
            for (DeliveryAggregator.PreparedPacket packet : prepared) {
                publications.publish(point -> deliverCurrent(point, packet));
            }
        });
    }

    private void deliverCurrent(
            CheckpointEncoder.CapturePoint point, DeliveryAggregator.PreparedPacket prepared) {
        deliver(point, prepared.packetId(), prepared.payload(), prepared.context());
    }

    private void deliver(
            CheckpointEncoder.CapturePoint point,
            int packetId,
            byte[] payload,
            CaptureContext context) {
        CaptureBridge.PacketSink currentSink = sink;
        if (state.get() != State.INSTALLED
                || currentSink == null
                || !currentSink.hasActiveSinks()) {
            return;
        }
        currentSink.accept(new CaptureBridge.CapturePacket(
                point.captureTimeNanos(),
                point.serverTick(),
                point.sequence(),
                PacketPhase.PLAY,
                packetId,
                payload,
                context));
    }

    private Optional<CaptureAnchor> anchorFor(UUID recipientId) {
        return argus.player(recipientId).map(this::anchor);
    }

    private CaptureAnchor anchor(PlayerAnchor player) {
        return new CaptureAnchor(
                Key.key(player.world()),
                new BlockPosition(
                        floorCoordinate(player.x()),
                        floorCoordinate(player.y()),
                        floorCoordinate(player.z())));
    }

    private static int floorCoordinate(double value) {
        return (int) Math.floor(value);
    }

    /** Seeds the relative-movement baseline from the authoritative checkpoint snapshot. */
    public void seedCheckpointEntityPosition(int entityId, String worldKey, double x, double y, double z) {
        captureState.seedEntityPosition(entityId, worldKey, x, y, z);
    }

    /** The boss bars active for at least one recipient in this world. */
    public java.util.List<dev.voldechse.replayframework.adapter.paper.capture.BossBarSnapshot> activeBossBars(
            String worldKey) {
        return captureState.bossBars().activeInWorld(worldKey);
    }

    /**
     * Captures one packet object a player is sent, on the connection's event
     * loop. Only PLAY packets of a player in the game are recorded. The
     * packet is encoded once, for the frame; its definition reads the object
     * itself.
     */
    private void capture(Channel channel, Object message) {
        // Without an active recording there is no consumer for the packet or
        // its state. The index is seeded from the checkpoint when a recording
        // starts.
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
            byte[] payload = encoded.get().payload();
            PacketDescriptor descriptor = descriptor(packetId);
            ClientboundPacketDefinition<?> definition = definition(packetId);
            CaptureDecision decision = decide(definition, message);
            if (decision.publishes()
                    && !registry.captureAllowed(
                            PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, packetId)) {
                return;
            }
            captureOrder.exclusive(publications -> {
                long serverTick = hooks.serverTick();
                // Context is read for discarded packets too: respawn and other
                // connection-local packets update the packet-relative state the
                // following events depend on.
                CaptureContext context = definition.captureContext(
                        message, descriptor, connectionId, captureState, serverTick);
                if (!decision.publishes()) {
                    return;
                }
                if (definition.worldWide()) {
                    context = context.asWorldWide();
                }
                if (decision.recipientState()) {
                    // The recipient's own state, such as its health. It has no
                    // packet position, so the scope uses the player's latest
                    // anchor. Apply it before the subject route overwrites the
                    // context route.
                    CaptureContext baseState = context;
                    CaptureContext state = anchorFor(connectionId)
                            .map(anchor -> baseState
                                    .withWorld(anchor.world())
                                    .withPosition(anchor.position()))
                            .orElse(baseState);
                    CaptureSubject subject = new CaptureSubject(
                            TrackSubject.player(connectionId), connectionName);
                    state = state.withSubject(subject)
                            .withDelivery(CaptureDelivery.recipientState(subject));
                    CaptureContext stateContext = state;
                    publications.publish(point -> deliver(
                            point, packetId, payload, stateContext));
                    return;
                }
                if (definition.suppressesRecipientState(
                        message,
                        captureState,
                        serverTick,
                        captureState.world(connectionId).orElse(null))) {
                    return;
                }
                if (definition.distribution().observable()) {
                    // The scene comes from the virtual observers; a connection
                    // only adds what no observer receives.
                    return;
                }
                if (definition.recordedFromPlayers()) {
                    PacketDelivery delivery = definition.packetDelivery();
                    if (!delivery.declared()) {
                        throw new IncompatibleAdapterException(
                                "packet definition is missing its packet delivery: "
                                        + definition.typeName());
                    }
                    if (delivery.fromSceneOnly()) {
                        return;
                    }
                    CaptureAudience audience = delivery.audience(message);
                    Optional<Object> identity = delivery.identity(message, payload);
                    List<DeliveryAggregator.PreparedPacket> prepared =
                            deliveryAggregator.capturePlayerCopy(
                                    packetId,
                                    payload,
                                    context,
                                    connectionId,
                                    connectionName,
                                    audience,
                                    identity,
                                    serverTick);
                    for (DeliveryAggregator.PreparedPacket packet : prepared) {
                        publications.publish(point -> deliverCurrent(point, packet));
                    }
                    return;
                }
                if (decision.disposition() == CaptureDisposition.SCENE) {
                    // A scene packet with no player-copy identity and no
                    // observer source is not scene data.
                    return;
                }
                CaptureContext directContext = context;
                publications.publish(point -> deliver(
                        point, packetId, payload, directContext));
            });
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    /**
     * Closes one connection. A boss bar whose last recipient leaves without a
     * remove packet gets a synthetic remove first, so a linear stream and a
     * seek after the disconnect agree on the bar's absence.
     */
    private void connectionClosed(UUID connectionId) {
        try {
            List<BossBarCaptureState.Removal> removals =
                    captureState.bossBars().lastRecipientRemovals(connectionId);
            for (BossBarCaptureState.Removal removal : removals) {
                publishBossBarRemoval(removal);
            }
            captureState.removeConnection(connectionId);
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    private void publishBossBarRemoval(BossBarCaptureState.Removal removal) {
        CaptureBridge.PacketSink currentSink = sink;
        if (state.get() != State.INSTALLED
                || currentSink == null
                || !currentSink.hasActiveSinks()) {
            return;
        }
        Object packet = hooks.bossBarRemove(removal.barId());
        Optional<PacketCodec.EncodedPacket> encoded = hooks.encodeObserved(packet);
        if (encoded.isEmpty()) {
            return;
        }
        PacketCodec.EncodedPacket wire = encoded.get();
        PacketDescriptor descriptor = descriptor(wire.packetId());
        ClientboundPacketDefinition<?> definition = definition(wire.packetId());
        PacketDelivery delivery = definition.packetDelivery();
        if (!delivery.declared() || delivery.fromSceneOnly()) {
            return;
        }
        Optional<Object> identity = delivery.identity(packet, wire.payload());
        for (String world : removal.worlds()) {
            UUID synthetic = UUID.nameUUIDFromBytes((
                    "replay:bossbar-disconnect:" + removal.barId() + ':' + world)
                    .getBytes(StandardCharsets.UTF_8));
            captureState.world(synthetic, world);
            CaptureSubject subject = new CaptureSubject(
                    TrackSubject.player(synthetic), "");
            captureOrder.publish(point -> {
                CaptureContext context = definition.captureContext(
                        packet, descriptor, synthetic, captureState, point.serverTick())
                        .withDelivery(CaptureDelivery.sharedState(subject, identity));
                currentSink.accept(new CaptureBridge.CapturePacket(
                        point.captureTimeNanos(), point.serverTick(), point.sequence(),
                        PacketPhase.PLAY, wire.packetId(), wire.payload(), context));
            });
            captureState.removeConnection(synthetic);
        }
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
            if (definition.suppressesObserved(packet, captureState, point.serverTick(), world)) {
                return;
            }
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
            UUID observationId, Object packet, UnaryOperator<CaptureContext> route, Optional<Key> world) {
        CaptureBridge.PacketSink currentSink = sink;
        if (state.get() != State.INSTALLED || currentSink == null || !currentSink.hasActiveSinks()) {
            return;
        }
        PacketCodec.EncodedPacket encoded = hooks.encodeState(packet);
        PacketDescriptor descriptor = descriptor(encoded.packetId());
        CaptureContext context = route.apply(new CaptureContext(
                descriptor.disposition(), world, Optional.empty(), Optional.empty(), Optional.empty())
                .observedBy(observationId));
        captureOrder.publish(point -> currentSink.accept(new CaptureBridge.CapturePacket(
                point.captureTimeNanos(), point.serverTick(), point.sequence(),
                PacketPhase.PLAY, encoded.packetId(), encoded.payload(), context)));
    }

    private void listenToServerSends() {
        try {
            ServerSends sends = ServerSends.open();
            sends.listen(this::publishBroadcast, this::publishDestruction);
            serverSends = sends;
            owner.getLogger().info("Recording sounds and effects where the server sends them");
        } catch (IOException | RuntimeException failure) {
            owner.getLogger().warning("The server could not be hooked, so sounds and effects are only recorded"
                    + " when a player in range receives them: " + failure.getMessage());
        }
    }

    private void silenceServerSends() {
        ServerSends sends = serverSends;
        serverSends = null;
        if (sends != null) {
            sends.silence();
        }
    }

    private void publishBroadcast(Object dimension, Object packet) {
        if (recordingNow()) {
            try {
                publishSent(hooks.dimensionKey(dimension), packet);
            } catch (Throwable failure) {
                fail(failure);
            }
        }
    }

    private void publishDestruction(Object level, Object[] progress) {
        if (recordingNow()) {
            try {
                publishSent(hooks.levelKey(level),
                        hooks.blockDestruction((int) progress[0], progress[1], (int) progress[2]));
            } catch (Throwable failure) {
                fail(failure);
            }
        }
    }

    private boolean recordingNow() {
        CaptureBridge.PacketSink currentSink = sink;
        return state.get() == State.INSTALLED && currentSink != null && currentSink.hasActiveSinks();
    }

    /**
     * Records one packet the server sends around a position. The hook is the
     * authority for this event: pending player copies of the same identity are
     * discarded and the event becomes one public scene packet.
     */
    private void publishSent(String world, Object packet) {
        PacketCodec.EncodedPacket encoded = hooks.encodeState(packet);
        PacketDescriptor descriptor = descriptor(encoded.packetId());
        if (!registry.captureAllowed(PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, encoded.packetId())) {
            return;
        }
        ClientboundPacketDefinition<?> definition = definition(encoded.packetId());
        if (definition.distribution().observable() || !definition.recordedFromPlayers()) {
            return;
        }
        PacketDelivery delivery = definition.packetDelivery();
        if (!delivery.declared() || delivery.fromSceneOnly()) {
            return;
        }
        CaptureAudience audience = delivery.audience(packet);
        if (audience != CaptureAudience.SERVER_AUTHORITY) {
            return;
        }
        Optional<Object> identity = delivery.identity(packet, encoded.payload());
        captureOrder.exclusive(publications -> {
            long serverTick = hooks.serverTick();
            CaptureContext context = definition.captureContext(
                    packet, descriptor, null, captureState, serverTick);
            if (definition.worldWide()) {
                context = context.asWorldWide();
            }
            context = context
                    .withWorld(Key.key(world))
                    .asServerSends();
            List<DeliveryAggregator.PreparedPacket> prepared =
                    deliveryAggregator.captureAuthority(
                            encoded.packetId(),
                            encoded.payload(),
                            context,
                            audience,
                            identity,
                            serverTick);
            for (DeliveryAggregator.PreparedPacket sent : prepared) {
                publications.publish(point -> deliverCurrent(point, sent));
            }
        });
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
        Bukkit.getPluginManager().registerEvents(connectionListener, owner);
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
        HandlerList.unregisterAll(connectionListener);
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

    /** Seeds context for connections already online when capture is installed. */
    private void seedOnlineConnections() {
        if (!Bukkit.isPrimaryThread()) {
            throw incompatible("Paper capture must be installed on the server thread", null);
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            seedConnection(player);
        }
    }

    /** Seeds one connection's world, entity and position from the live player. */
    private void seedConnection(Player player) {
        UUID connectionId = player.getUniqueId();
        String world = player.getWorld().getKey().toString();
        int entityId = player.getEntityId();
        var location = player.getLocation();
        captureState.world(connectionId, world);
        captureState.connectionEntityId(connectionId, entityId);
        captureState.entityPosition(
                connectionId, entityId, world, location.getX(), location.getY(), location.getZ());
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
