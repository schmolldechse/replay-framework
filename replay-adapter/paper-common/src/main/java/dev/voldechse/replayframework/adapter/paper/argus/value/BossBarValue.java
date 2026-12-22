package dev.voldechse.replayframework.adapter.paper.argus.value;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The boss bars of a world. A bar is part of the scene while it is visible and
 * one of its players is in the watch's coverage of that world.
 *
 * <p>Used on the server thread only.</p>
 *
 * @param <E> the version's boss bar
 */
public abstract class BossBarValue<E> implements WatchValue<SortedMap<UUID, BossBarValue.Bar<E>>> {

    /**
     * One bar of the scene.
     *
     * @param event the native bar, from which its packets are built
     * @param name its title
     * @param progress its progress
     * @param style colour and overlay
     * @param flags darkened screen, boss music and world fog
     */
    public record Bar<E>(E event, Object name, float progress, List<Object> style, List<Boolean> flags) {
        public Bar {
            Objects.requireNonNull(event, "event");
            Objects.requireNonNull(name, "name");
            style = List.copyOf(style);
            flags = List.copyOf(flags);
        }
    }

    /** Every bar the server has shown that is alive. */
    protected abstract List<E> bars();

    /** The bar's reading, or empty when it is not part of the scene. */
    protected abstract Optional<Bar<E>> look(E bar);

    /** The identity of a bar. */
    protected abstract UUID id(E bar);

    protected abstract Object add(E bar);

    protected abstract Object remove(UUID id);

    protected abstract Object progress(E bar);

    protected abstract Object name(E bar);

    protected abstract Object style(E bar);

    protected abstract Object flags(E bar);

    @Override
    public final String key() {
        return "bossbar";
    }

    @Override
    public final SortedMap<UUID, Bar<E>> read() {
        SortedMap<UUID, Bar<E>> present = new TreeMap<>();
        for (E bar : bars()) {
            look(bar).ifPresent(reading -> present.put(id(bar), reading));
        }
        return present;
    }

    @Override
    public final List<Object> packets(SortedMap<UUID, Bar<E>> reading) {
        return reading.values().stream().map(bar -> add(bar.event())).toList();
    }

    @Override
    public final List<Object> changes(SortedMap<UUID, Bar<E>> sent, SortedMap<UUID, Bar<E>> current) {
        List<Object> packets = new ArrayList<>();
        sent.keySet().stream()
                .filter(id -> !current.containsKey(id))
                .forEach(id -> packets.add(remove(id)));
        for (Map.Entry<UUID, Bar<E>> entry : current.entrySet()) {
            Bar<E> before = sent.get(entry.getKey());
            Bar<E> now = entry.getValue();
            if (before == null) {
                packets.add(add(now.event()));
                continue;
            }
            if (before.progress() != now.progress()) {
                packets.add(progress(now.event()));
            }
            if (!before.name().equals(now.name())) {
                packets.add(name(now.event()));
            }
            if (!before.style().equals(now.style())) {
                packets.add(style(now.event()));
            }
            if (!before.flags().equals(now.flags())) {
                packets.add(flags(now.event()));
            }
        }
        return packets;
    }

    @Override
    public final List<Object> leaving(SortedMap<UUID, Bar<E>> sent) {
        return sent.keySet().stream().map(this::remove).toList();
    }
}
