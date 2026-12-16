package dev.voldechse.replayframework.core.metadata;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import dev.voldechse.replayframework.core.ownership.Owned;
import dev.voldechse.replayframework.core.ownership.OwnedRegistry;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.kyori.adventure.key.Key;
import org.bukkit.plugin.Plugin;

/**
 * The metadata definitions known to the runtime, each owned by the plugin that
 * registered it.
 *
 * <p>The codec of the registration is the one that reads and writes the stored
 * values. A caller's key only has to describe the same type and query
 * operations.</p>
 */
@Singleton
public final class MetadataRegistry implements Owned {
    private final OwnedRegistry<RegisteredKey<?>> definitions = new OwnedRegistry<>("metadata key");

    /**
     * Creates the registry with the key of the framework, the markers.
     *
     * @param markers the marker kinds the editor offers
     */
    @Inject
    public MetadataRegistry(MarkerRegistry markers) {
        Objects.requireNonNull(markers, "markers");
        ReplayMetadataKey<?> key = ReplayMarkers.key(markers::keys);
        definitions.builtIn(key.key(), new RegisteredKey<>(key));
    }

    /**
     * Registers one metadata key of a plugin.
     *
     * @param owner the plugin
     * @param key metadata definition
     * @param <T> metadata value type
     * @throws IllegalArgumentException when the name is taken
     * @throws IllegalStateException when the plugin is not enabled
     */
    public <T> void register(Plugin owner, ReplayMetadataKey<T> key) {
        Objects.requireNonNull(key, "key");
        // The handle is what the registry compares, so keep it per key instance.
        RegisteredKey<?> handle = definitions.find(key.key())
                .filter(existing -> existing.definition() == key)
                .orElseGet(() -> new RegisteredKey<>(key));
        definitions.register(owner, key.key(), handle);
    }

    /**
     * Finds a definition by its canonical namespaced key.
     *
     * @param key canonical metadata key
     * @return registered definition when present
     */
    public Optional<RegisteredKey<?>> find(Key key) {
        return definitions.find(key);
    }

    /** Returns the registered definitions, ordered by their key. */
    public List<ReplayMetadataKey<?>> keys() {
        return definitions.values().stream()
                .<ReplayMetadataKey<?>>map(RegisteredKey::definition)
                .toList();
    }

    /**
     * Resolves a canonical key and fails when no definition is registered.
     *
     * @param key canonical metadata key
     * @return registered definition
     * @throws IllegalStateException when the key is not registered
     */
    public RegisteredKey<?> require(Key key) {
        Key canonicalKey = Objects.requireNonNull(key, "key");
        return find(canonicalKey).orElseThrow(() ->
                new IllegalStateException(
                        "metadata key is not registered: " + canonicalKey.asString()));
    }

    /**
     * Resolves a typed definition and verifies that the supplied key describes
     * the registered one.
     *
     * @param key typed metadata definition
     * @param <T> metadata value type
     * @return registered definition with the same type
     * @throws IllegalArgumentException when type or query operations differ
     */
    @SuppressWarnings("unchecked")
    public <T> RegisteredKey<T> require(ReplayMetadataKey<T> key) {
        ReplayMetadataKey<T> requested = Objects.requireNonNull(key, "key");
        RegisteredKey<?> registered = require(requested.key());
        ReplayMetadataKey<?> definition = registered.definition();
        if (!definition.type().equals(requested.type())
                || !definition.queryCapabilities().operations()
                        .equals(requested.queryCapabilities().operations())) {
            throw new IllegalArgumentException(
                    "metadata key conflicts with existing definition: " + requested.key().asString());
        }
        return (RegisteredKey<T>) registered;
    }

    @Override
    public void retire(Plugin owner) {
        definitions.retire(owner);
    }

    @Override
    public void purge() {
        definitions.purge();
    }

    /** Immutable handle used by core and database adapters without exposing the registry map. */
    public record RegisteredKey<T>(ReplayMetadataKey<T> definition) {
        public RegisteredKey {
            Objects.requireNonNull(definition, "definition");
        }
    }
}
