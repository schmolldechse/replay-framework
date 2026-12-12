package dev.voldechse.replayframework.hook;

import java.util.function.BiConsumer;

/**
 * What the lines the agent inserted into the server call. The agent puts this
 * class on the bootstrap class path, where the server's classes and the plugin
 * see the same one; it therefore knows JDK types only.
 */
public final class ServerHook {

    /** Receives the dimension and packet of every broadcast around a position. */
    public static volatile BiConsumer<Object, Object> broadcasts;
    /** Receives the level and the arguments of every block-breaking progress. */
    public static volatile BiConsumer<Object, Object[]> destructions;
    /** How many server methods the agent changed. */
    public static volatile int hooked;

    private ServerHook() {
    }

    /** Called at the start of {@code PlayerList.broadcast}. */
    public static void broadcast(Object dimension, Object packet) {
        BiConsumer<Object, Object> listener = broadcasts;
        if (listener != null) {
            try {
                listener.accept(dimension, packet);
            } catch (Throwable ignored) {
                // The server's send must happen whatever the listener does.
            }
        }
    }

    /** Called at the start of {@code ServerLevel.destroyBlockProgress}. */
    public static void destroyBlockProgress(Object level, int breakerId, Object position, int progress) {
        BiConsumer<Object, Object[]> listener = destructions;
        if (listener != null) {
            try {
                listener.accept(level, new Object[] {breakerId, position, progress});
            } catch (Throwable ignored) {
                // See above.
            }
        }
    }
}
