package dev.voldechse.replayframework.adapter.paper.playback;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.paper.channel.PipelineNames;
import dev.voldechse.replayframework.adapter.paper.channel.ReplayChannelWriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.paper.playback.scene.SceneModel;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewResetter;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerGate;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerOutboundQueue;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerParts;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerRewriter;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerScene;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerSimulation;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.adapter.playback.scene.ObserverAnchor;
import dev.voldechse.replayframework.adapter.playback.scene.ShownScene;
import dev.voldechse.replayframework.adapter.playback.viewer.OutboundBacklog;
import dev.voldechse.replayframework.adapter.playback.viewer.PlaybackEmissionMode;
import dev.voldechse.replayframework.adapter.playback.viewer.ShownPosition;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.RecordedEntity;
import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import io.netty.channel.Channel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;

/**
 * Playback to one viewer, shared by every Paper version.
 *
 * <p>Frames pass a fixed pipeline: the registry decides whether a frame may
 * be replayed at all, the scene notes it, the world filter keeps frames of
 * worlds the viewer does not watch, the rewriter moves it into the session's
 * identity space, and the {@link ReplayChannelWriter} writes it past the
 * server's encoder. A {@link ViewerOutboundQueue} runs all of this on the
 * connection's event loop while the connection is writable, so the viewer's
 * connection sets the pace, and a {@link ViewerGate} keeps conflicting live
 * scene packets from the viewer.</p>
 *
 * <p>A playback ends once, by {@link #close()} or by a failure. Both run the
 * same teardown, which takes back everything the bridge added to the
 * viewer's client and connection.</p>
 *
 * <p>What depends on the Minecraft version comes from {@link ViewerParts}.</p>
 */
public final class PaperPlaybackBridge implements PlaybackBridge {

    private final Channel channel;
    private final int observerEntityId;
    private final PacketRegistry registry;
    private final ViewerParts parts;
    private final ViewerScene scene;
    /** Guards the shown model and position, which change together. */
    private final Object shownLock = new Object();
    private final ViewResetter resetter;
    private final PacketCodec<Object> codec;
    private final ViewerGate gate;
    private final ReplayChannelWriter writer;
    private final ViewerOutboundQueue queue;
    private final AtomicReference<Consumer<Throwable>> failureHandler;
    /** Set once, by whatever ends the playback first. */
    private final AtomicReference<Teardown> teardown = new AtomicReference<>();
    private final AtomicReference<ViewerRewriter> rewriter = new AtomicReference<>();
    /** The recorded world the viewer watches; the frames it is given are of this world or of none. */
    private final AtomicReference<String> viewedWorld = new AtomicReference<>();
    private volatile Consumer<BlockInteraction> blockInteractions;
    private SceneModel model;
    private volatile ShownPosition shownPosition = ShownPosition.START;
    private String shownWorld;

    /**
     * Opens the playback boundary of one viewer and installs the gate and
     * the replay writer on the connection's event loop.
     *
     * @param hooks the version-specific half of playback
     * @param viewer the viewer
     * @param failureHandler receives a failure of the playback
     */
    public PaperPlaybackBridge(PlaybackHooks hooks, Player viewer, Consumer<Throwable> failureHandler) {
        Objects.requireNonNull(hooks, "hooks");
        Objects.requireNonNull(viewer, "viewer");
        this.observerEntityId = viewer.getEntityId();
        this.registry = Objects.requireNonNull(hooks.registry(), "registry");
        this.failureHandler = new AtomicReference<>(Objects.requireNonNull(failureHandler, "failureHandler"));
        this.channel = Objects.requireNonNull(hooks.channel(viewer), "channel");
        this.parts = hooks.open(viewer, channel, new ViewerParts.Callbacks() {
            @Override
            public void write(Object packet) {
                writeNativePacket(packet);
            }

            @Override
            public void fail(Throwable failure) {
                PaperPlaybackBridge.this.fail(failure);
            }
        });
        this.scene = parts.scene();
        this.model = scene.newModel();
        this.resetter = parts.resetter();
        this.codec = parts.codec();
        this.writer = new ReplayChannelWriter(channel, this::fail, new ReplayChannelWriter.ConnectionListener() {
            @Override
            public void writabilityChanged() {
                queue().connectionChanged();
            }

            @Override
            public void closed() {
                queue().connectionClosed();
            }
        });
        this.queue = new ViewerOutboundQueue(
                channel, writer::writable, writer::flush, this::isTerminal, this::fail, System::nanoTime);
        this.gate = new ViewerGate(registry, parts::classify, this::fail);
        try {
            channel.eventLoop().execute(this::install);
        } catch (Throwable failure) {
            fail(failure);
            throw failure instanceof RuntimeException runtime
                    ? runtime
                    : new IllegalStateException("playback gate installation failed", failure);
        }
    }

    @Override
    public void setIdentityContext(PlaybackIdentityContext context) {
        Objects.requireNonNull(context, "context");
        requireUsable("setIdentityContext");
        if (!rewriter.compareAndSet(null, parts.rewriter(context, observerEntityId))) {
            throw new IllegalStateException("playback identity context was already bound");
        }
    }

    @Override
    public void setFailureHandler(Consumer<Throwable> failureHandler) {
        Objects.requireNonNull(failureHandler, "failureHandler");
        if (isTerminal()) {
            throw new IllegalStateException("playback bridge is already closed");
        }
        this.failureHandler.set(failureHandler);
    }

    @Override
    public List<ObserverAnchor> observerAnchors(String world, List<RawPacketFrame> frames) {
        return scene.observerAnchors(world, frames);
    }

    @Override
    public void activateReplayIsolation() {
        requireUsable("activateReplayIsolation");
        gate.activateIsolation();
        // After the gate: a live change that comes first is in the board read.
        parts.hideLiveScoreboard(packets -> {
            if (!isTerminal()) {
                queue.enqueue(List.of(() -> packets.forEach(this::writeNativePacket)));
            }
        });
    }

    @Override
    public void show(List<RawPacketFrame> frames, PlaybackEmissionMode mode, ShownPosition through) {
        Objects.requireNonNull(frames, "frames");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(through, "through");
        requireUsable("show");
        List<RawPacketFrame> replayed = replayable(frames, mode);
        String world;
        synchronized (shownLock) {
            world = shownWorld;
            observe(model, world, replayed);
            shownPosition = through;
        }
        enqueue(world, replayed);
    }

    @Override
    public void rebuild(List<RawPacketFrame> frames, ShownPosition through) {
        Objects.requireNonNull(frames, "frames");
        Objects.requireNonNull(through, "through");
        requireUsable("rebuild");
        List<RawPacketFrame> replayed = replayable(frames, PlaybackEmissionMode.RECONSTRUCTION);
        String world = viewedWorld.get();
        // The new model is built aside; the old scene stays readable until it replaces it.
        SceneModel rebuilt = scene.newModel();
        observe(rebuilt, world, replayed);
        synchronized (shownLock) {
            model = rebuilt;
            shownWorld = world;
            shownPosition = through;
        }
        queue.enqueue(List.of(() -> {
            // The rebuilt view replaces the live world the viewer may have
            // received after a world change.
            gate.resumeIsolation();
            resetter.reset();
            ViewerRewriter current = rewriter.get();
            if (current != null) {
                current.simulation().resetView();
                current.resetView();
            }
        }));
        enqueue(world, replayed);
    }

    @Override
    public ShownPosition shownPosition() {
        return shownPosition;
    }

    @Override
    public ShownScene shown() {
        synchronized (shownLock) {
            Map<Integer, RecordedEntity> views = model.views();
            ViewerRewriter current = rewriter.get();
            return new ShownScene(
                    shownPosition,
                    Optional.ofNullable(shownWorld),
                    shownWorld == null ? List.of() : model.entities(shownWorld),
                    model.players(),
                    clientEntityId -> {
                        if (current == null) {
                            return Optional.empty();
                        }
                        OptionalInt recorded = current.recordedEntityId(clientEntityId);
                        return recorded.isPresent()
                                ? Optional.ofNullable(views.get(recorded.getAsInt()))
                                : Optional.empty();
                    });
        }
    }

    private List<RawPacketFrame> replayable(List<RawPacketFrame> frames, PlaybackEmissionMode mode) {
        List<RawPacketFrame> replayed = new ArrayList<>(frames.size());
        for (RawPacketFrame frame : List.copyOf(frames)) {
            if (shouldReplay(frame, mode, registry)) {
                replayed.add(frame);
            }
        }
        return replayed;
    }

    private void observe(SceneModel target, String world, List<RawPacketFrame> frames) {
        for (RawPacketFrame frame : frames) {
            PacketDescriptor descriptor = registry.find(
                            PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, frame.packetId())
                    .orElseThrow(() -> incompatible("replay packet descriptor disappeared from the verified registry"));
            target.observe(world, frame, descriptor.typeName());
        }
    }

    /** @param world the recorded world the scene shows, which the frames are of */
    private void enqueue(String world, List<RawPacketFrame> frames) {
        List<Runnable> operations = new ArrayList<>(frames.size());
        for (RawPacketFrame frame : frames) {
            operations.add(() -> processFrame(world, frame));
        }
        queue.enqueue(operations);
    }

    @Override
    public void simulate(boolean running, PlaybackSpeed speed) {
        Objects.requireNonNull(speed, "speed");
        ViewerRewriter current = rewriter.get();
        if (current == null || isTerminal()) {
            return;
        }
        ViewerSimulation simulation = current.simulation();
        simulation.playback(running, speed.multiplier());
        // Read when it is written: the state then is the newest, in order with the frames before.
        queue.enqueue(List.of(() -> writeNativePacket(parts.tickingState(simulation.state()))));
    }

    @Override
    public CompletionStage<Void> awaitOutboundIdle() {
        return queue.awaitIdle();
    }

    @Override
    public OutboundBacklog outboundBacklog() {
        return queue.backlog();
    }

    @Override
    public void discardQueuedReplayPackets() {
        requireUsable("discardQueuedReplayPackets");
        queue.clear(new CancellationException("playback outbound queue was superseded by a seek"));
    }

    /**
     * Ends the playback and returns once nothing of it is left on the
     * viewer's connection, also when a failure ended it before. An
     * integration may move the viewer back right after.
     */
    @Override
    public void close() {
        terminate();
        Teardown ending = teardown.get();
        if (channel.eventLoop().inEventLoop()) {
            tearDown(ending);
        } else {
            ending.done.join();
        }
    }

    @Override
    public void viewWorld(String recordedWorld) {
        viewedWorld.set(Objects.requireNonNull(recordedWorld, "recordedWorld"));
    }

    @Override
    public List<RecordedPlayer> players(String world, List<RawPacketFrame> frames) {
        return scene.players(world, frames);
    }

    private Optional<RecordedEntity> entity(int clientEntityId) {
        ViewerRewriter current = rewriter.get();
        if (current == null) {
            return Optional.empty();
        }
        OptionalInt recorded = current.recordedEntityId(clientEntityId);
        if (!recorded.isPresent()) {
            return Optional.empty();
        }
        synchronized (shownLock) {
            return model.entity(recorded.getAsInt());
        }
    }

    @Override
    public Optional<SubjectState> decodeState(RecordedSubject subject, List<RawPacketFrame> frames) {
        return scene.decodeState(subject, frames);
    }

    @Override
    public Optional<SubjectState> decodeBlock(BlockPosition position, List<RawPacketFrame> frames) {
        return scene.decodeBlock(position, frames);
    }

    @Override
    public void setBlockInteractionHandler(Consumer<BlockInteraction> handler) {
        this.blockInteractions = Objects.requireNonNull(handler, "handler");
    }

    /**
     * Reads the viewer's use and attack packets aimed at replay entities, and
     * its clicks on recorded containers, and hands them to the playback; the
     * server never sees them.
     */
    @Override
    public void setInteractionHandler(Consumer<EntityInteraction> handler) {
        Objects.requireNonNull(handler, "handler");
        ViewerParts.Interactions interactions = new ViewerParts.Interactions() {
            @Override
            public Optional<RecordedEntity> entity(int clientEntityId) {
                return PaperPlaybackBridge.this.entity(clientEntityId);
            }

            @Override
            public void entityInteracted(EntityInteraction interaction) {
                handler.accept(interaction);
            }

            @Override
            public Optional<BlockInteraction> block(BlockPosition position, EquipmentSlot hand) {
                return blockInteraction(position, hand);
            }

            @Override
            public void blockInteracted(BlockInteraction interaction) {
                Consumer<BlockInteraction> current = blockInteractions;
                if (current != null) {
                    current.accept(interaction);
                }
            }

            @Override
            public void fail(Throwable failure) {
                PaperPlaybackBridge.this.fail(failure);
            }
        };
        channel.eventLoop().execute(() -> {
            if (!isTerminal()) {
                parts.installInteractions(channel, interactions);
            }
        });
    }

    /** The viewer's click on a recorded container of the viewed world, when there is one at the position. */
    private Optional<BlockInteraction> blockInteraction(BlockPosition position, EquipmentSlot hand) {
        String world = viewedWorld.get();
        if (world == null || blockInteractions == null) {
            return Optional.empty();
        }
        Optional<Key> container;
        synchronized (shownLock) {
            container = model.container(world, position);
        }
        return container
                .map(block -> new BlockInteraction(Key.key(world), position, block, hand));
    }

    /** Drops every recorded packet that has no explicit safe replay contract. */
    public static boolean shouldReplay(RawPacketFrame frame, PlaybackEmissionMode mode, PacketRegistry registry) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(registry, "registry");
        PacketDescriptor descriptor = registry.find(
                        PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, frame.packetId())
                .orElse(null);
        return descriptor != null
                && descriptor.replayable()
                && (mode == PlaybackEmissionMode.LIVE || descriptor.checkpointRelevant())
                && registry.replayAllowed(PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, frame.packetId());
    }

    private void processFrame(String world, RawPacketFrame frame) {
        // A client can only apply packets of the world it is in; a chunk of
        // another dimension has a different height and breaks the connection.
        // What was queued before the viewer changed worlds is out of date.
        if (isTerminal() || !Objects.equals(world, viewedWorld.get())) {
            return;
        }
        PacketDescriptor descriptor = registry.find(
                        PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, frame.packetId())
                .orElseThrow(() -> incompatible("replay packet descriptor disappeared from the verified registry"));
        ViewerRewriter current = rewriter.get();
        if (current == null) {
            throw incompatible("playback identity context is not bound");
        }
        PacketRewriteResult result = current.rewrite(frame, descriptor, codec);
        switch (result.decision()) {
            case FAIL -> throw incompatible("replay packet could not be isolated: " + result.reason());
            case DROP_LOCAL -> { }
            case SEND -> {
                Object packet = result.packet().orElseThrow();
                if (!resetter.observe(packet)) {
                    return;
                }
                PacketDescriptor output = result.outputPacketId()
                        .map(packetId -> registry.find(PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, packetId)
                                .filter(PacketDescriptor::replayable)
                                .filter(candidate -> registry.replayAllowed(
                                        candidate.phase(), candidate.direction(), candidate.packetId()))
                                .orElseThrow(() -> incompatible(
                                        "rewritten packet output ID is not permitted by the verified registry")))
                        .orElse(descriptor);
                writer.write(current.encode(packet, output, codec));
            }
        }
    }

    /** Writes a packet the version's parts built, such as a removal, after the registry allowed it. */
    private void writeNativePacket(Object packet) {
        PacketCodec.EncodedPacket encoded = codec.encode(packet);
        if (encoded.phase() != PacketPhase.PLAY || encoded.direction() != PacketDescriptor.Direction.CLIENTBOUND) {
            throw incompatible("playback packet is not PLAY clientbound");
        }
        PacketDescriptor descriptor = registry.find(encoded.phase(), encoded.direction(), encoded.packetId())
                .orElseThrow(() -> incompatible("playback packet is not in the verified registry"));
        if (!descriptor.replayable()
                || !registry.replayAllowed(encoded.phase(), encoded.direction(), encoded.packetId())) {
            throw incompatible("playback packet is blocked by the verified registry");
        }
        writer.write(encoded);
    }

    /** Adds the gate and the replay writer; on the event loop, unless the playback already ended. */
    private void install() {
        if (isTerminal()) {
            return;
        }
        try {
            if (channel.pipeline().get(ViewerGate.HANDLER_NAME) != null) {
                throw incompatible("reserved playback handler name is already in use");
            }
            if (channel.pipeline().get(PipelineNames.ENCODER) == null) {
                throw incompatible("viewer connection has no packet encoder");
            }
            channel.pipeline().addAfter(PipelineNames.ENCODER, ViewerGate.HANDLER_NAME, gate);
            writer.install();
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    /** The queue; the writer's callbacks reach it only after the constructor installed the anchor. */
    private ViewerOutboundQueue queue() {
        return queue;
    }

    private void requireUsable(String operation) {
        if (isTerminal()) {
            throw new IllegalStateException("playback bridge cannot " + operation + " after it ended");
        }
    }

    private boolean isTerminal() {
        return teardown.get() != null;
    }

    private void fail(Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        if (!terminate()) {
            return;
        }
        try {
            failureHandler.get().accept(failure);
        } catch (Throwable ignored) {
            // A diagnostic callback must not terminate the caller or loop.
        }
    }

    /**
     * Ends the playback and queues its teardown, so it never runs inside the
     * frame or packet that led here. Returns whether this call ended it.
     */
    private boolean terminate() {
        Teardown ending = new Teardown();
        if (!teardown.compareAndSet(null, ending)) {
            return false;
        }
        gate.close();
        try {
            channel.eventLoop().execute(() -> tearDown(ending));
        } catch (Throwable rejected) {
            // A closed event loop takes the connection and its handlers with it.
            ending.done.complete(null);
        }
        return true;
    }

    /**
     * Takes back what the replay added to the viewer's client and connection,
     * once, on the event loop. Running there puts it after the frame batch
     * that may still be running, and the removals are written while the replay
     * writer is still installed. Best effort: the viewer may be gone.
     */
    private void tearDown(Teardown ending) {
        if (!ending.started.compareAndSet(false, true)) {
            return;
        }
        bestEffort(queue::clear);
        bestEffort(() -> {
            if (channel.pipeline().context(gate) != null) {
                channel.pipeline().remove(gate);
            }
        });
        bestEffort(() -> parts.uninstallInteractions(channel));
        if (channel.isActive()) {
            bestEffort(() -> {
                resetter.detach();
                writer.flush();
            });
            // Only now can the live names appear again.
            bestEffort(parts::restoreLiveScoreboard);
        }
        bestEffort(() -> {
            ViewerRewriter current = rewriter.getAndSet(null);
            if (current != null) {
                current.clear();
            }
        });
        bestEffort(writer::uninstall);
        ending.done.complete(null);
    }

    private static void bestEffort(Runnable step) {
        try {
            step.run();
        } catch (Throwable ignored) {
            // The viewer disconnected or the server stops; the other steps still run.
        }
    }

    private static IncompatibleAdapterException incompatible(String message) {
        return new IncompatibleAdapterException(message);
    }

    /** The one teardown of a playback. */
    private static final class Teardown {
        private final AtomicBoolean started = new AtomicBoolean();
        private final CompletableFuture<Void> done = new CompletableFuture<>();
    }
}
