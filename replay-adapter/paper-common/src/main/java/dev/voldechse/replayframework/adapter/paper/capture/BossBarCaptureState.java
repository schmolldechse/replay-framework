package dev.voldechse.replayframework.adapter.paper.capture;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.bossbar.BossBar;

/**
 * The active boss bars of capture, folded from the per-recipient packets the
 * server sends.
 *
 * <p>Paper sends add and remove packets only to the affected player and
 * updates to every player of the bar. A raw remove therefore must not remove
 * the bar from the scene while another recipient in the same world still has
 * it. This state keeps the complete current bar and the recipients per world,
 * so the delta stream and checkpoints share one union model.</p>
 *
 * <p>All methods are synchronized: definitions update the state in capture
 * order, the checkpoint snapshot reads it on the server thread.</p>
 */
public final class BossBarCaptureState {

    private final Map<UUID, Entry> bars = new LinkedHashMap<>();

    /** Adds or refreshes a bar for one recipient in a world. */
    public synchronized void add(UUID recipient, String world, UUID barId, BossBar bar) {
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(barId, "barId");
        Objects.requireNonNull(bar, "bar");
        Entry entry = bars.get(barId);
        if (entry == null) {
            entry = new Entry(copy(bar));
            bars.put(barId, entry);
        } else {
            entry.bar = copy(bar);
        }
        entry.recipients.put(recipient, world);
    }

    /** Removes one recipient from a bar; the bar disappears when its last recipient does. */
    public synchronized void remove(UUID recipient, UUID barId) {
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(barId, "barId");
        Entry entry = bars.get(barId);
        if (entry == null) {
            return;
        }
        entry.recipients.remove(recipient);
        if (entry.recipients.isEmpty()) {
            bars.remove(barId);
        }
    }

    /** Applies an update to a known bar and returns whether the bar is known. */
    public synchronized boolean update(UUID barId, Consumer<BossBar> update) {
        Objects.requireNonNull(barId, "barId");
        Objects.requireNonNull(update, "update");
        Entry entry = bars.get(barId);
        if (entry == null) {
            return false;
        }
        update.accept(entry.bar);
        return true;
    }

    /** Moves every bar of a recipient to its new world after a dimension change. */
    public synchronized void moveRecipient(UUID recipient, String world) {
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(world, "world");
        for (Entry entry : bars.values()) {
            if (entry.recipients.containsKey(recipient)) {
                entry.recipients.put(recipient, world);
            }
        }
    }

    /**
     * Returns the bars whose last recipient is this connection.
     *
     * <p>The caller publishes a synthetic remove before
     * {@link #removeRecipient(UUID)} drops the state. A bar that still has
     * another recipient is not returned.</p>
     *
     * @param recipient connection that is closing
     * @return bars and the worlds in which the connection was the last recipient
     */
    public synchronized List<Removal> lastRecipientRemovals(UUID recipient) {
        if (recipient == null) {
            return List.of();
        }
        List<Removal> removals = new ArrayList<>();
        for (Map.Entry<UUID, Entry> bar : bars.entrySet()) {
            Entry entry = bar.getValue();
            if (entry.recipients.size() == 1 && entry.recipients.containsKey(recipient)) {
                removals.add(new Removal(bar.getKey(), Set.copyOf(entry.recipients.values())));
            }
        }
        return List.copyOf(removals);
    }

    /** Forgets all bars of one connection or scene. */
    public synchronized void removeRecipient(UUID recipient) {
        if (recipient == null) {
            return;
        }
        bars.values().forEach(entry -> entry.recipients.remove(recipient));
        bars.entrySet().removeIf(entry -> entry.getValue().recipients.isEmpty());
    }

    /** Whether a recipient in this world has this bar. */
    public synchronized boolean activeInWorld(UUID barId, String world) {
        Entry entry = bars.get(barId);
        return entry != null && entry.recipients.containsValue(world);
    }

    /** The bars active for at least one recipient in this world, with copied state. */
    public synchronized List<BossBarSnapshot> activeInWorld(String world) {
        Objects.requireNonNull(world, "world");
        List<BossBarSnapshot> result = new ArrayList<>();
        for (Map.Entry<UUID, Entry> bar : bars.entrySet()) {
            if (bar.getValue().recipients.containsValue(world)) {
                result.add(new BossBarSnapshot(bar.getKey(), copy(bar.getValue().bar)));
            }
        }
        return List.copyOf(result);
    }

    public synchronized void clear() {
        bars.clear();
    }

    private static BossBar copy(BossBar bar) {
        BossBar copy = BossBar.bossBar(bar.name(), bar.progress(), bar.color(), bar.overlay());
        for (BossBar.Flag flag : bar.flags()) {
            copy.addFlag(flag);
        }
        return copy;
    }

    /**
     * One bar that disappears when its recipient disconnects.
     *
     * @param barId the bar's lifecycle ID
     * @param worlds the worlds in which the recipient had it
     */
    public record Removal(UUID barId, Set<String> worlds) {
        public Removal {
            Objects.requireNonNull(barId, "barId");
            worlds = Set.copyOf(Objects.requireNonNull(worlds, "worlds"));
            if (worlds.isEmpty()) {
                throw new IllegalArgumentException("a boss-bar removal needs a world");
            }
        }
    }

    private static final class Entry {
        private BossBar bar;
        private final Map<UUID, String> recipients = new LinkedHashMap<>();

        private Entry(BossBar bar) {
            this.bar = bar;
        }
    }
}
