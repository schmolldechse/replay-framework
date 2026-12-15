package dev.voldechse.replayframework.core.metadata;

import com.google.inject.Inject;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.UnknownMetadataValue;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.kyori.adventure.key.Key;

/**
 * The one place that turns stored metadata documents into public snapshots and
 * back.
 *
 * <p>Registered keys are decoded through their codec. Everything else stays an
 * {@link UnknownMetadataValue}: keys this server does not know, for example
 * after a plugin was removed, and registered keys whose stored value no longer
 * matches their codec. Unknown values are never dropped by another mutation
 * and can be removed without a registration.</p>
 */
public final class MetadataDecoder {

    private final MetadataRegistry registry;

    /**
     * Creates a decoder over the runtime metadata registry.
     *
     * @param registry registered key definitions
     */
    @Inject
    public MetadataDecoder(MetadataRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
        // The framework's own key must be known on every path, including the
        // catalog path that does not instantiate the metadata service.
        this.registry.register(ReplayMarkers.KEY);
    }

    /**
     * Decodes one stored metadata document.
     *
     * @param replayId replay identifier
     * @param title replay title
     * @param description replay description
     * @param revision metadata revision
     * @param stored stored metadata values
     * @return immutable snapshot with typed and unknown values
     * @throws IllegalStateException when a stored key is not a valid namespaced key
     */
    public ReplayMetadata decode(
            ReplayId replayId,
            String title,
            String description,
            long revision,
            Document stored) {
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(stored, "stored");
        Map<Key, Object> values = new LinkedHashMap<>();
        Map<Key, UnknownMetadataValue> unknownValues = new LinkedHashMap<>();
        for (Map.Entry<String, Node> entry : stored.entries().entrySet()) {
            Key key;
            try {
                key = Key.key(entry.getKey());
            } catch (RuntimeException exception) {
                throw new IllegalStateException("invalid metadata key: " + entry.getKey(), exception);
            }
            Node raw = Objects.requireNonNull(entry.getValue(), "metadata value");
            Optional<MetadataRegistry.RegisteredKey<?>> registered = registry.find(key);
            if (registered.isEmpty()) {
                unknownValues.put(key, new UnknownMetadataValue(key, raw));
                continue;
            }
            MetadataRegistry.RegisteredKey<?> definition = registered.orElseThrow();
            try {
                Object value = MetadataValues.decode(definition.definition(), raw);
                if (!definition.definition().type().isInstance(value)) {
                    throw new IllegalArgumentException("decoded metadata value has the wrong type");
                }
                values.put(key, value);
            } catch (RuntimeException exception) {
                unknownValues.put(key, new UnknownMetadataValue(key, raw));
            }
        }
        return new ReplayMetadata(replayId, title, description, revision, values, unknownValues);
    }

    /**
     * Encodes one public snapshot into the stored document form.
     *
     * @param metadata snapshot to encode
     * @return stored metadata values
     */
    public Document encode(ReplayMetadata metadata) {
        Objects.requireNonNull(metadata, "metadata");
        Document.Builder stored = Document.builder();
        for (Map.Entry<Key, Object> entry : metadata.values().entrySet()) {
            MetadataRegistry.RegisteredKey<?> registered = registry.require(entry.getKey());
            stored.put(
                    entry.getKey().asString(),
                    MetadataValues.encode(registered.definition(), entry.getValue()));
        }
        for (Map.Entry<Key, UnknownMetadataValue> entry : metadata.unknownValues().entrySet()) {
            UnknownMetadataValue value = entry.getValue();
            if (!entry.getKey().equals(value.key())) {
                throw new IllegalArgumentException("unknown metadata value key does not match its map key");
            }
            stored.put(entry.getKey().asString(), value.raw());
        }
        return stored.build();
    }
}
