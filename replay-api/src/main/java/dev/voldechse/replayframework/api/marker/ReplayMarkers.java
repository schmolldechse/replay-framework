package dev.voldechse.replayframework.api.marker;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.Shape;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.type.ValueType;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.key.Key;

/**
 * The markers of a replay, stored as the metadata value {@link #KEY}.
 *
 * <p>A marker is written as one object: {@code at}, {@code type} and, when
 * set, {@code style} next to the fields of the data. {@code at}, {@code type}
 * and {@code style} are therefore not available to the data. A marker of a kind
 * nobody has registered stays as it is and appears in the editor as plain
 * fields.</p>
 */
public final class ReplayMarkers {
    /** The most markers a replay keeps. */
    public static final int MAX_MARKERS = 1024;

    /** The most characters the data of one marker may have when written as JSON. */
    public static final int MAX_DATA_LENGTH = 4096;

    /** A marker without data. */
    public static final MarkerKey<Void> PLAIN = MarkerKey.of(
            Key.key("replay", "plain"),
            ValueType.of(Void.class),
            Codec.<Void>of("empty object", ignored -> Document.empty(), node -> null));

    static final List<String> RESERVED_FIELDS = List.of("at", "type", "style");

    private static final Map<Key, MarkerKey<?>> REGISTERED = new ConcurrentHashMap<>();

    private static final Codec<Marker> MARKER = Codec.<Marker>of("marker", ReplayMarkers::encode, ReplayMarkers::decode)
            .shaped(ReplayMarkers::markerShape);

    /** The markers of a replay in order of time. */
    public static final ReplayMetadataKey<List<Marker>> KEY = ReplayMetadataKey.of(
            Key.key("replay", "markers"),
            new ValueType<List<Marker>>() {},
            Codecs.listOf(MARKER),
            QueryCapabilities.none());

    static {
        register(PLAIN);
    }

    private ReplayMarkers() {
    }

    /**
     * Makes a kind known to the editor.
     *
     * @param key the kind
     * @throws IllegalArgumentException when another key has this name
     */
    public static void register(MarkerKey<?> key) {
        Objects.requireNonNull(key, "key");
        MarkerKey<?> existing = REGISTERED.putIfAbsent(key.key(), key);
        if (existing != null && existing != key) {
            throw new IllegalArgumentException("marker key already registered: " + key.key().asString());
        }
    }

    /** @return the registered kinds */
    public static List<MarkerKey<?>> registered() {
        return List.copyOf(REGISTERED.values());
    }

    private static Node encode(Marker marker) {
        Document.Builder builder = Document.builder()
                .put("at", Codecs.DURATION.encode(marker.at()))
                .put("type", Codecs.key().encode(marker.type()));
        marker.style().ifPresent(style -> builder.put("style", style));
        return builder.putAll(marker.data()).build();
    }

    private static Marker decode(Node node) {
        Document document = Codecs.DOCUMENT.decode(node);
        Duration at = document.require("at", Codecs.DURATION);
        Key type = document.require("type", Codecs.key());
        Optional<String> style = document.get("style", Codecs.STRING);
        Document data = document;
        for (String reserved : RESERVED_FIELDS) {
            data = data.without(reserved);
        }
        try {
            return new Marker(at, type, data, style);
        } catch (IllegalArgumentException invalid) {
            throw DocumentException.invalid(invalid.getMessage(), invalid);
        }
    }

    private static Shape markerShape() {
        Map<String, Shape> variants = new LinkedHashMap<>();
        for (MarkerKey<?> registered : REGISTERED.values()) {
            Shape data = registered.codec().shape();
            List<Shape.Property> properties = new ArrayList<>(base());
            if (data instanceof Shape.Structure structure) {
                properties.addAll(structure.properties().get());
            }
            variants.put(registered.key().asString(),
                    new Shape.Structure(registered.key(), registered.key().asString(), () -> properties));
        }
        return new Shape.Union(ReplayMarkers.class, "Marker", "type", variants);
    }

    private static List<Shape.Property> base() {
        return List.of(
                new Shape.Property("at", true, Shape.text(Shape.Format.DURATION)),
                new Shape.Property("style", false, Shape.text(Shape.Format.PLAIN)));
    }

    /**
     * Limits a list of markers to the allowed size and orders it by time.
     *
     * @param markers the markers
     * @return at most {@link #MAX_MARKERS} markers, earliest first
     */
    public static List<Marker> normalize(List<Marker> markers) {
        List<Marker> sorted = new ArrayList<>(markers);
        sorted.sort(java.util.Comparator.comparing(Marker::at));
        return List.copyOf(sorted.size() > MAX_MARKERS ? sorted.subList(0, MAX_MARKERS) : sorted);
    }
}
