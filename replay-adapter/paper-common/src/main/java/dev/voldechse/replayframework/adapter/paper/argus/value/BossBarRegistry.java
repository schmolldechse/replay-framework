package dev.voldechse.replayframework.adapter.paper.argus.value;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The boss bars the server has shown to a player. The server keeps no list of them, so the server
 * hook names each one. Bars that are no longer used by the server are removed automatically. Safe
 * from any thread.
 */
public final class BossBarRegistry {

    private final Set<Object> bars = Collections.newSetFromMap(new WeakHashMap<>());

    /** Remembers a native boss bar. */
    public synchronized void add(Object bar) {
        bars.add(Objects.requireNonNull(bar, "bar"));
    }

    /** The bars still alive, as the version's bar type. */
    public synchronized <E> List<E> all(Class<E> type) {
        List<E> alive = new ArrayList<>(bars.size());
        bars.forEach(bar -> alive.add(type.cast(bar)));
        return alive;
    }
}
