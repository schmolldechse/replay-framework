package dev.voldechse.replayframework.core.metadata.edit;

import dev.voldechse.replayframework.api.document.Shape;
import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.core.remote.Requests;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Writes the {@link Shape} of a value as the browser reads it. A structure or
 * union is written once, with a number; where it occurs again, which a type
 * that contains itself does, a reference names the number.
 */
final class ShapeDocuments {

    /** A shape that goes deeper is not one of a Java type; the rest is raw JSON. */
    private static final int MAX_DEPTH = 64;

    private final Map<Object, Integer> written = new IdentityHashMap<>();

    private ShapeDocuments() {
    }

    static Document write(Shape shape) {
        return new ShapeDocuments().node(shape, 0);
    }

    private Document node(Shape shape, int depth) {
        if (depth == MAX_DEPTH) {
            return kind("any").build();
        }
        return switch (shape) {
            case Shape.Any any -> kind("any").build();
            case Shape.Bool bool -> kind("boolean").build();
            case Shape.Numeric numeric -> kind(numeric.whole() ? "integer" : "number").build();
            case Shape.Text text -> kind("text")
                    .put("format", text.format().name().toLowerCase(Locale.ROOT))
                    .build();
            case Shape.Choice choice -> {
                List<Node> values = new ArrayList<>();
                choice.values().forEach(value -> values.add(Requests.string(value)));
                yield kind("choice").put("values", ArrayNode.of(values)).build();
            }
            case Shape.Sequence sequence -> kind("list")
                    .put("unique", sequence.unique())
                    .put("items", node(sequence.element(), depth + 1))
                    .build();
            case Shape.Dictionary dictionary -> kind("map")
                    .put("keys", node(dictionary.key(), depth + 1))
                    .put("values", node(dictionary.value(), depth + 1))
                    .build();
            case Shape.Structure structure -> {
                Integer known = written.get(structure.identity());
                if (known != null) {
                    yield kind("ref").put("id", known.intValue()).build();
                }
                Document.Builder object = kind("object")
                        .put("id", number(structure.identity()))
                        .put("name", Requests.string(structure.name()));
                List<Node> properties = new ArrayList<>();
                for (Shape.Property property : structure.properties().get()) {
                    properties.add(Document.builder()
                            .put("name", Requests.string(property.name()))
                            .put("required", property.required())
                            .put("type", node(property.shape(), depth + 1))
                            .build());
                }
                yield object.put("properties", ArrayNode.of(properties)).build();
            }
            case Shape.Union union -> {
                Integer known = written.get(union.identity());
                if (known != null) {
                    yield kind("ref").put("id", known.intValue()).build();
                }
                Document.Builder value = kind("union")
                        .put("id", number(union.identity()))
                        .put("name", Requests.string(union.name()))
                        .put("discriminator", Requests.string(union.discriminator()));
                List<Node> variants = new ArrayList<>();
                union.variants().forEach((name, variant) -> variants.add(Document.builder()
                        .put("name", Requests.string(name))
                        .put("type", node(variant, depth + 1))
                        .build()));
                yield value.put("variants", ArrayNode.of(variants)).build();
            }
        };
    }

    private int number(Object identity) {
        int number = written.size();
        written.put(identity, number);
        return number;
    }

    private static Document.Builder kind(String name) {
        return Document.builder().put("kind", name);
    }
}
