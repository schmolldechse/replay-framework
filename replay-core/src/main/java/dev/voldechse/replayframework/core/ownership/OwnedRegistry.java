package dev.voldechse.replayframework.core.ownership;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import net.kyori.adventure.key.Key;
import org.bukkit.plugin.Plugin;

/**
 * Thread-safe definitions by name, each owned by one plugin or built into the
 * framework. A name belongs to one definition until its owner is disabled.
 *
 * @param <V> the definition
 */
public final class OwnedRegistry<V> implements Owned {
    private final ConcurrentMap<Key, Entry<V>> entries = new ConcurrentHashMap<>();
    private final String kind;

    /**
     * @param kind what is registered, for error messages
     */
    public OwnedRegistry(String kind) {
        this.kind = Objects.requireNonNull(kind, "kind");
    }

    /**
     * Adds a definition of the framework itself, which is never released.
     *
     * @param name the name
     * @param value the definition
     */
    public void builtIn(Key name, V value) {
        put(name, new Entry<>(null, Objects.requireNonNull(value, "value"), false));
    }

    /**
     * Adds a definition of a plugin. Registering the same instance again is
     * accepted.
     *
     * @param owner the plugin
     * @param name the name
     * @param value the definition
     * @throws IllegalArgumentException when the name is taken
     * @throws IllegalStateException when the plugin is not enabled
     */
    public void register(Plugin owner, Key name, V value) {
        Owned.requireEnabled(owner);
        put(name, new Entry<>(owner, Objects.requireNonNull(value, "value"), false));
    }

    private void put(Key name, Entry<V> candidate) {
        entries.compute(Objects.requireNonNull(name, "name"), (ignored, existing) -> {
            if (existing == null || existing.retired()
                    || existing.owner() == candidate.owner() && existing.value() == candidate.value()) {
                return candidate;
            }
            throw new IllegalArgumentException(kind + " already registered: " + name.asString());
        });
    }

    /** @return the definition of this name */
    public Optional<V> find(Key name) {
        return Optional.ofNullable(entries.get(Objects.requireNonNull(name, "name"))).map(Entry::value);
    }

    /** @return the definitions, ordered by their name */
    public List<V> values() {
        return entries.entrySet().stream()
                .sorted(java.util.Comparator.comparing(entry -> entry.getKey().asString()))
                .map(entry -> entry.getValue().value())
                .toList();
    }

    @Override
    public void retire(Plugin owner) {
        Objects.requireNonNull(owner, "owner");
        // Identity: a reloaded plugin equals its predecessor by name.
        entries.replaceAll((name, entry) -> entry.owner() == owner
                ? new Entry<>(owner, entry.value(), true)
                : entry);
    }

    @Override
    public void purge() {
        entries.values().removeIf(Entry::retired);
    }

    private record Entry<V>(Plugin owner, V value, boolean retired) {
    }
}
