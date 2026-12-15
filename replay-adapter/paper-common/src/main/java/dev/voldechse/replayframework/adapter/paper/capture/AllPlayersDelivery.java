package dev.voldechse.replayframework.adapter.paper.capture;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Decides whether an event reached every online player, such as a chat
 * message to all of them.
 *
 * <p>The protocol does not tell a message for everyone from one a plugin sent
 * to a group, so an event is public only when every online player received
 * it. It counts copies like a single recipient does: when one player received
 * the event twice, it happened twice.</p>
 *
 * <p>Fewer than {@link #MIN_PLAYERS} online players cannot tell the two apart:
 * a message to the only player online reaches everyone online. Nothing counts
 * as public then.</p>
 *
 * <p>The copies of one event are sent in one server tick, but each connection
 * writes its copy on its own thread, so an event stays open for the tick it
 * was first seen in and the next one.</p>
 */
final class AllPlayersDelivery {

    /** The fewest online players for which reaching all of them says anything. */
    static final int MIN_PLAYERS = 2;
    /** Ticks an event stays open after the tick it was first seen in. */
    private static final long OPEN_TICKS = 1L;

    private final Supplier<Set<UUID>> onlinePlayers;
    private final Map<Object, Event> open = new HashMap<>();
    private long sweptTick = -1L;

    /**
     * @param onlinePlayers the connections of the players that are online now;
     *                      read on every copy, so it may be a live set
     */
    AllPlayersDelivery(Supplier<Set<UUID>> onlinePlayers) {
        this.onlinePlayers = Objects.requireNonNull(onlinePlayers, "onlinePlayers");
    }

    /**
     * Counts one copy. Returns whether this copy completes the event, which
     * means every online player has now received it once more than the last
     * time it was reported. The caller then records that event once.
     *
     * @param event what all copies of the event share, including the world
     *              when the copies differ in it
     * @param recipient the connection that received this copy
     * @param tick the server tick of the copy
     */
    synchronized boolean received(Object event, UUID recipient, long tick) {
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(recipient, "recipient");
        sweep(tick);
        Event open = this.open.get(event);
        if (open == null || open.expiredAt(tick)) {
            open = new Event(tick);
            this.open.put(event, open);
        }
        open.copies.merge(recipient, 1, Integer::sum);
        Set<UUID> online = new HashSet<>(onlinePlayers.get());
        if (online.size() < MIN_PLAYERS) {
            return false;
        }
        int everyone = Integer.MAX_VALUE;
        for (UUID player : online) {
            everyone = Math.min(everyone, open.copies.getOrDefault(player, 0));
        }
        if (everyone <= open.reported) {
            return false;
        }
        open.reported = everyone;
        return true;
    }

    /** Number of open events; for tests. */
    synchronized int openEvents() {
        return open.size();
    }

    private void sweep(long tick) {
        if (tick <= sweptTick) {
            return;
        }
        sweptTick = tick;
        for (Iterator<Event> events = open.values().iterator(); events.hasNext(); ) {
            if (events.next().expiredAt(tick)) {
                events.remove();
            }
        }
    }

    private static final class Event {
        private final long firstTick;
        private final Map<UUID, Integer> copies = new HashMap<>();
        private int reported;

        private Event(long firstTick) {
            this.firstTick = firstTick;
        }

        private boolean expiredAt(long tick) {
            return tick > firstTick + OPEN_TICKS;
        }
    }
}
