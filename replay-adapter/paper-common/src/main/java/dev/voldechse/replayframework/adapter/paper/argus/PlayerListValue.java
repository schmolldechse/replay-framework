package dev.voldechse.replayframework.adapter.paper.argus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The players of the server with their profiles, as the tab list shows them.
 * A client needs the profile to render a recorded player.
 *
 * <p>Used on the server thread only.</p>
 *
 * @param <P> the version's server player
 */
public abstract class PlayerListValue<P> implements WatchValue<SortedMap<UUID, PlayerListValue.Entry<P>>> {

    /**
     * One player of the list.
     *
     * @param player the native player, from which its packet is built
     * @param shown everything the list shows about the player
     */
    public record Entry<P>(P player, List<Object> shown) {
        public Entry {
            Objects.requireNonNull(player, "player");
            shown = List.copyOf(shown);
        }
    }

    /** Every online player. */
    protected abstract List<P> players();

    protected abstract UUID id(P player);

    /** What the list shows about a player; never holding {@code null}. */
    protected abstract List<Object> shown(P player);

    /** The packet that adds or refreshes these players, detached from the live ones. */
    protected abstract Object add(List<P> players);

    protected abstract Object remove(List<UUID> players);

    @Override
    public final String key() {
        return "players";
    }

    @Override
    public final SortedMap<UUID, Entry<P>> read() {
        SortedMap<UUID, Entry<P>> players = new TreeMap<>();
        players().forEach(player -> players.put(id(player), new Entry<>(player, shown(player))));
        return players;
    }

    @Override
    public final List<Object> packets(SortedMap<UUID, Entry<P>> reading) {
        return reading.isEmpty()
                ? List.of()
                : List.of(add(reading.values().stream().map(Entry::player).toList()));
    }

    @Override
    public final List<Object> leaving(SortedMap<UUID, Entry<P>> sent) {
        return sent.isEmpty() ? List.of() : List.of(remove(List.copyOf(sent.keySet())));
    }

    @Override
    public final List<Object> changes(SortedMap<UUID, Entry<P>> sent, SortedMap<UUID, Entry<P>> current) {
        List<Object> packets = new ArrayList<>(2);
        List<UUID> gone = sent.keySet().stream().filter(id -> !current.containsKey(id)).toList();
        if (!gone.isEmpty()) {
            packets.add(remove(gone));
        }
        List<P> changed = new ArrayList<>();
        for (Map.Entry<UUID, Entry<P>> entry : current.entrySet()) {
            Entry<P> before = sent.get(entry.getKey());
            if (before == null || !before.shown().equals(entry.getValue().shown())) {
                changed.add(entry.getValue().player());
            }
        }
        if (!changed.isEmpty()) {
            packets.add(add(changed));
        }
        return packets;
    }
}
