package dev.voldechse.replayframework.hook;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * What the lines the agent inserted into the server call. The agent's jar is on
 * the bootstrap class path, where the server's classes and the plugin see the
 * same class; it therefore knows JDK types only.
 */
public final class ServerHook {

    /** Receives what the server sends to everyone around a place, on the sending thread. */
    public interface Listener {

        /** A packet the server is about to broadcast around a position of this dimension. */
        void broadcast(Object dimension, double x, double y, double z, Object packet);

        /** The breaking progress of a block that the level is about to send. */
        void destroyBlockProgress(Object level, int breakerId, Object position, int progress);

        /** A packet the server is about to send to everyone who tracks this entity. */
        void trackedSend(Object entity, Object packet);

        /** A boss bar a player is about to be shown; every kind of bar passes here. */
        void bossBar(Object bar);

        /**
         * A particle packet the level is about to send to these players, which
         * are all players of the level when it is addressed to the world.
         */
        void particles(Object packet, Object level, Object receivers);

        /**
         * An explosion that has just worked out what it destroys.
         *
         * @param blocks how many blocks it affects
         * @param source the entity that exploded, or {@code null}
         */
        void explosion(Object explosion, int blocks, Object smallParticles, Object largeParticles,
                Object blockParticles, Object sound, Object source, Object level);

        /** An event the level is about to announce to every player of the server. */
        void globalLevelEvent(Object level, int type, Object position, int data);

        /**
         * The server changed something that holds state a recording keeps: a
         * block, the contents of a block entity or of an entity's inventory.
         *
         * @param owner what the server changed: a level or chunk with a
         *              position, a block entity, an entity or an inventory
         * @param position the block position, or {@code null} when the owner
         *                 alone says what changed
         * @param state the block state that is about to be set, or {@code null}
         */
        void stateChanged(Object owner, Object position, Object state);
    }

    private static final AtomicReference<Listener> LISTENER = new AtomicReference<>();
    /** The server methods the agent has changed. */
    private static final Set<String> HOOKED = ConcurrentHashMap.newKeySet();

    private ServerHook() {
    }

    /**
     * Checks that the server's send methods call this class. A class the
     * server has not used yet, such as the tracker of an entity in a world
     * without one, is loaded first, so that the agent can change it.
     *
     * @param server the class loader of the server's classes
     * @throws IllegalStateException naming the methods that are not hooked
     */
    public static void requireHooked(ClassLoader server) {
        for (HookTransformer.Target target : HookTransformer.SERVER) {
            if (!HOOKED.contains(target.method())) {
                try {
                    Class.forName(target.owner().replace('/', '.'), false, server);
                } catch (ClassNotFoundException ignored) {
                    // Reported below with the methods that are not hooked.
                }
            }
        }
        List<String> missing = HookTransformer.SERVER.stream()
                .map(HookTransformer.Target::method)
                .filter(method -> !HOOKED.contains(method))
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("the agent did not hook " + String.join(", ", missing));
        }
    }

    static void hooked(HookTransformer.Target target) {
        HOOKED.add(target.method());
    }

    /**
     * @throws IllegalStateException when another listener is installed
     */
    public static void install(Listener listener) {
        Objects.requireNonNull(listener, "listener");
        if (!LISTENER.compareAndSet(null, listener)) {
            throw new IllegalStateException("the server hook already has a listener");
        }
    }

    /** Removes this listener; another one stays. */
    public static void uninstall(Listener listener) {
        LISTENER.compareAndSet(listener, null);
    }

    /** Called at the start of {@code PlayerList.broadcast}. */
    public static void broadcast(Object dimension, double x, double y, double z, Object packet) {
        Listener listener = LISTENER.get();
        if (listener != null) {
            try {
                listener.broadcast(dimension, x, y, z, packet);
            } catch (Throwable ignored) {
                // The server's send must happen whatever the listener does.
            }
        }
    }

    /** Called at the start of {@code ServerLevel.destroyBlockProgress}. */
    public static void destroyBlockProgress(Object level, int breakerId, Object position, int progress) {
        Listener listener = LISTENER.get();
        if (listener != null) {
            try {
                listener.destroyBlockProgress(level, breakerId, position, progress);
            } catch (Throwable ignored) {
                // See above.
            }
        }
    }

    /** Called at the start of {@code ServerBossEvent.addPlayer}. */
    public static void bossBar(Object bar) {
        Listener listener = LISTENER.get();
        if (listener != null) {
            try {
                listener.bossBar(bar);
            } catch (Throwable ignored) {
                // See above.
            }
        }
    }

    /** Called in {@code ServerLevel.sendParticlesSource} once the packet is built. */
    public static void particles(Object packet, Object level, Object receivers) {
        Listener listener = LISTENER.get();
        if (listener != null) {
            try {
                listener.particles(packet, level, receivers);
            } catch (Throwable ignored) {
                // See above.
            }
        }
    }

    /** Called in {@code ServerLevel.explode0} after the explosion. */
    public static void explosion(Object explosion, int blocks, Object smallParticles, Object largeParticles,
            Object blockParticles, Object sound, Object source, Object level) {
        Listener listener = LISTENER.get();
        if (listener != null) {
            try {
                listener.explosion(explosion, blocks, smallParticles, largeParticles,
                        blockParticles, sound, source, level);
            } catch (Throwable ignored) {
                // See above.
            }
        }
    }

    /** Called at the start of {@code ServerLevel.globalLevelEvent}. */
    public static void globalLevelEvent(Object level, int type, Object position, int data) {
        Listener listener = LISTENER.get();
        if (listener != null) {
            try {
                listener.globalLevelEvent(level, type, position, data);
            } catch (Throwable ignored) {
                // See above.
            }
        }
    }

    /** Called at the start of every method the agent hooks to learn that state changed. */
    public static void stateChanged(Object owner, Object position, Object state) {
        Listener listener = LISTENER.get();
        if (listener != null) {
            try {
                listener.stateChanged(owner, position, state);
            } catch (Throwable ignored) {
                // See above.
            }
        }
    }

    /** Called at the start of {@code ChunkMap.TrackedEntity.sendToTrackingPlayersAndSelf}. */
    public static void trackedSend(Object entity, Object packet) {
        Listener listener = LISTENER.get();
        if (listener != null) {
            try {
                listener.trackedSend(entity, packet);
            } catch (Throwable ignored) {
                // See above.
            }
        }
    }
}
