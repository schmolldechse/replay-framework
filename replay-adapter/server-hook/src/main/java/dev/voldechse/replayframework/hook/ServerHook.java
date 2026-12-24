package dev.voldechse.replayframework.hook;

import dev.voldechse.replayframework.hook.event.ServerEvent;
import dev.voldechse.replayframework.hook.point.HookPoint;
import dev.voldechse.replayframework.hook.server.ServerHookPoints;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The entry point for the calls that the agent inserts into the server. The agent's jar is on the
 * bootstrap class path, where the server's classes and the plugin see the same class. It therefore
 * knows JDK types only.
 */
public final class ServerHook {

    /** Receives what the server does, on the thread it does it on. */
    @FunctionalInterface
    public interface Listener {

        /** Called before or after an action of the server, as described by the event. */
        void happened(ServerEvent event);
    }

    private static final AtomicReference<Listener> LISTENER = new AtomicReference<>();
    /** The changes the agent has made. */
    private static final Set<HookPoint> HOOKED = ConcurrentHashMap.newKeySet();

    private ServerHook() {
    }

    /**
     * Checks that the server's methods call this class. A class the
     * server has not used yet, such as the tracker of an entity in a world
     * without one, is loaded first, so that the agent can change it.
     *
     * @param server the class loader of the server's classes
     * @throws IllegalStateException naming the methods that are not hooked
     */
    public static void requireHooked(ClassLoader server) {
        for (HookPoint point : ServerHookPoints.ALL) {
            if (!HOOKED.contains(point)) {
                try {
                    Class.forName(point.method().owner().replace('/', '.'), false, server);
                } catch (ClassNotFoundException ignored) {
                    // Reported below with the methods that are not hooked.
                }
            }
        }
        List<String> missing = ServerHookPoints.ALL.stream()
                .filter(point -> !HOOKED.contains(point))
                .map(point -> point.method().toString())
                .distinct()
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("the agent did not hook " + String.join(", ", missing));
        }
    }

    static void hooked(HookPoint point) {
        HOOKED.add(point);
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

    /** Removes this listener, but not one that has replaced it. */
    public static void uninstall(Listener listener) {
        LISTENER.compareAndSet(listener, null);
    }

    /** Called by the inserted lines. */
    public static void happened(ServerEvent event) {
        Listener listener = LISTENER.get();
        if (listener != null) {
            try {
                listener.happened(event);
            } catch (Throwable ignored) {
                // An exception of the listener does not affect the server.
            }
        }
    }
}
