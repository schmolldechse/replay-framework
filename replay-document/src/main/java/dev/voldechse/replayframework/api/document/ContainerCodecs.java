package dev.voldechse.replayframework.api.document;

import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/** The list, set and map codecs behind {@link Codec#listOf()} and its siblings. */
final class ContainerCodecs {

    private ContainerCodecs() {
    }

    static <T> Codec<List<T>> list(Codec<T> element) {
        Objects.requireNonNull(element, "element");
        return Codec.of("array of " + element.describe(), list -> {
            List<Node> nodes = new ArrayList<>(list.size());
            for (int index = 0; index < list.size(); index++) {
                try {
                    nodes.add(element.encode(list.get(index)));
                } catch (DocumentException failure) {
                    throw failure.within(index);
                }
            }
            return new ArrayNode(nodes);
        }, node -> {
            if (!(node instanceof ArrayNode array)) {
                throw DocumentException.wrongType("array", node);
            }
            List<T> values = new ArrayList<>(array.size());
            for (int index = 0; index < array.size(); index++) {
                try {
                    values.add(element.decode(array.get(index)));
                } catch (DocumentException failure) {
                    throw failure.within(index);
                }
            }
            return Collections.unmodifiableList(values);
        }).shaped(() -> new Shape.Sequence(element.shape(), false));
    }

    static <T> Codec<Set<T>> set(Codec<T> element) {
        Codec<List<T>> list = list(element);
        return Codec.of("array of unique " + element.describe(),
                set -> list.encode(new ArrayList<>(set)),
                node -> {
                    List<T> values = list.decode(node);
                    Set<T> set = new LinkedHashSet<>();
                    for (int index = 0; index < values.size(); index++) {
                        if (!set.add(values.get(index))) {
                            throw DocumentException.invalid("duplicate element").within(index);
                        }
                    }
                    return Collections.unmodifiableSet(set);
                }).shaped(() -> new Shape.Sequence(element.shape(), true));
    }

    static <K, T> Codec<Map<K, T>> map(Function<? super K, String> writeKey,
                                       Function<String, ? extends K> readKey, Codec<T> value) {
        Objects.requireNonNull(writeKey, "writeKey");
        Objects.requireNonNull(readKey, "readKey");
        Objects.requireNonNull(value, "value");
        return Codec.of("object of " + value.describe(), map -> {
            Document.Builder builder = Document.builder();
            map.forEach((key, entry) -> {
                String name = writeKey.apply(key);
                try {
                    builder.put(name, value.encode(entry));
                } catch (DocumentException failure) {
                    throw failure.within(name);
                }
            });
            return builder.build();
        }, node -> {
            if (!(node instanceof Document document)) {
                throw DocumentException.wrongType("object", node);
            }
            Map<K, T> map = new LinkedHashMap<>();
            document.entries().forEach((name, entry) -> {
                K key;
                try {
                    key = readKey.apply(name);
                } catch (DocumentException failure) {
                    throw failure.within(name);
                } catch (RuntimeException invalid) {
                    throw DocumentException.invalid("invalid key", invalid).within(name);
                }
                try {
                    map.put(key, value.decode(entry));
                } catch (DocumentException failure) {
                    throw failure.within(name);
                }
            });
            return Collections.unmodifiableMap(map);
        }).shaped(() -> new Shape.Dictionary(Shape.text(Shape.Format.PLAIN), value.shape()));
    }
}
