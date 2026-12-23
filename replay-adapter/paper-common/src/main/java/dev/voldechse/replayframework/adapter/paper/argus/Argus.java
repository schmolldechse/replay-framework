package dev.voldechse.replayframework.adapter.paper.argus;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.paper.argus.eye.EyePlacement;
import dev.voldechse.replayframework.adapter.paper.argus.eye.EyeSpec;
import dev.voldechse.replayframework.adapter.paper.argus.eye.LatticeEyePlacement;
import dev.voldechse.replayframework.adapter.paper.argus.eye.PlayerAnchor;
import dev.voldechse.replayframework.adapter.paper.argus.platform.ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.argus.platform.ArgusServices;
import dev.voldechse.replayframework.adapter.paper.argus.sink.ArgusSinks;
import dev.voldechse.replayframework.adapter.paper.argus.state.StateChange;
import dev.voldechse.replayframework.adapter.paper.argus.state.StateChanges;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Argus, the virtual-observer system: places eyes for recording scopes and
 * merges what the eyes of one recording see into one scene per world.
 *
 * <p>Bounded regions get a lattice of fixed eyes. Worlds get companion eyes
 * that follow the recording's players (see {@link ArgusWatch}). Every watch
 * has scenes of its own, so nothing a watch publishes depends on another
 * recording.</p>
 *
 * <p>This class is shared by all adapters. It owns planning, lifecycle and
 * merging; an {@link ArgusPlatform} supplies the version-specific eye and
 * packets, and {@link ArgusSinks} receives the typed observations.</p>
 *
 * <p>{@link #watch(Request)}, {@link #coverage(Request)} and closing a watch
 * are safe from any thread. Changes take effect on the next {@link #tick()},
 * which the adapter calls once per server tick on the server thread.</p>
 */
public final class Argus implements SceneObservation, AutoCloseable {

    private final ArgusServices services;
    private final ArgusSinks sinks;
    private final Queue<Runnable> commands = new ConcurrentLinkedQueue<>();
    private final StateChanges changes = new StateChanges();
    private final List<ArgusWatch> watches = new ArrayList<>();
    /** Every watch from the moment it is requested, readable from any thread. */
    private final Set<ArgusWatch> routed = new CopyOnWriteArraySet<>();
    private volatile List<PlayerAnchor> online = List.of();
    private volatile boolean closed;

    public Argus(
            ArgusPlatform platform,
            ArgusSinks sinks,
            LongSupplier serverTick,
            Consumer<Throwable> failureHandler) {
        this.services = new ArgusServices(
                Objects.requireNonNull(platform, "platform"),
                Objects.requireNonNull(serverTick, "serverTick"),
                Objects.requireNonNull(failureHandler, "failureHandler"),
                () -> closed);
        this.sinks = Objects.requireNonNull(sinks, "sinks");
    }

    /** What a watch on this request sees when it opens. */
    private Coverage coverage(Request request) {
        List<EyeSpec> eyes = new ArrayList<>(fixedEyes(request));
        ArgusWatch.followed(request, online).forEach(player -> eyes.add(player.eye()));
        return ArgusWatch.coverage(eyes);
    }

    /**
     * The observations whose recording keeps the state of a subject right now.
     * The state packets a player's own connection receives belong to those and
     * no other. May be called from any thread.
     */
    public List<UUID> holding(TrackSubject subject) {
        Objects.requireNonNull(subject, "subject");
        List<UUID> observations = new ArrayList<>(1);
        for (ArgusWatch watch : routed) {
            if (watch.subjects().contains(subject)) {
                observations.add(watch.observationId());
            }
        }
        return observations;
    }

    /**
     * The observations whose recording something belongs to that no eye
     * receives. What applies in every world belongs to every recording that
     * sees anything. May be called from any thread.
     *
     * @param target the track it belongs to
     * @param position the block it happened at, or {@code null} when it concerns its whole world
     */
    public List<UUID> covering(TrackTarget target, BlockPosition position) {
        List<UUID> observations = new ArrayList<>(1);
        for (ArgusWatch watch : routed) {
            if (watch.covers(target, position)) {
                observations.add(watch.observationId());
            }
        }
        return observations;
    }

    /**
     * Tells the watches that the server changed state a recording keeps; they
     * look at it in the next tick. May be called from any thread.
     */
    public void stateChanged(StateChange change) {
        changes.add(Objects.requireNonNull(change, "change"));
    }

    /**
     * Records a change of an entity that no eye receives, in every scene that
     * shows the entity now. Called on the server thread, so it lies between
     * the entity's packets where it happened.
     *
     * @param packets the native packets that say what changed
     */
    public void entityChanged(String world, int entityId, List<Object> packets) {
        for (ArgusWatch watch : watches) {
            watch.entityChanged(world, entityId, packets);
        }
    }

    @Override
    public Watch watch(Request request) {
        Objects.requireNonNull(request, "request");
        List<EyeSpec> fixed = fixedEyes(request);
        ArgusWatch watch = new ArgusWatch(
                services, sinks, request, fixed, coverage(request),
                closing -> {
                    routed.remove(closing);
                    commands.add(() -> close(closing));
                });
        routed.add(watch);
        commands.add(() -> open(watch));
        return watch;
    }

    /** Applies pending watch changes, follows players, drives the eyes and samples world state. */
    public void tick() {
        if (closed) {
            return;
        }
        try {
            List<PlayerAnchor> players = List.copyOf(services.platform().players());
            online = players;
            for (Runnable command = commands.poll(); command != null; command = commands.poll()) {
                command.run();
            }
            long serverTick = services.serverTick().getAsLong();
            StateChanges.Drained drained = changes.drain();
            for (ArgusWatch watch : watches) {
                watch.tick(players, serverTick, drained);
            }
        } catch (Throwable failure) {
            services.failureHandler().accept(failure);
        }
    }

    /** Closes every eye without publishing their teardown. */
    @Override
    public void close() {
        closed = true;
        commands.clear();
        routed.clear();
        watches.forEach(ArgusWatch::closeQuietly);
        watches.clear();
    }

    private List<EyeSpec> fixedEyes(Request request) {
        EyePlacement placement = new LatticeEyePlacement(
                request.options().maxEyesPerRegion(), request.options().maxViewDistance());
        List<EyeSpec> specs = new ArrayList<>();
        for (CuboidRegion region : request.scope().regions()) {
            specs.addAll(placement.plan(
                    region, services.platform().trackingRangeBlocks(region.world().asString())));
        }
        return specs;
    }

    private void open(ArgusWatch watch) {
        if (watch.closeRequested()) {
            return;
        }
        watch.open();
        watches.add(watch);
    }

    private void close(ArgusWatch watch) {
        if (watches.remove(watch)) {
            watch.closeEyes();
        }
    }
}
