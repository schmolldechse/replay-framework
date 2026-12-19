package dev.voldechse.replayframework.adapter.inspect;

import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;

/**
 * Turns any object into a {@link PacketField} tree: rules first, then plain
 * values, containers, and finally the object's own fields. The tree is
 * bounded in depth, size and text length, and a value that cannot be read
 * says so instead of failing the whole packet.
 */
public final class FieldWalker {

    /** Deepest nesting of a tree. */
    static final int MAX_DEPTH = 12;
    /** Most nodes of a tree. */
    static final int MAX_NODES = 4_000;
    /** Most children of one node. */
    static final int MAX_CHILDREN = 256;
    /** Longest value text. */
    static final int MAX_TEXT = 4_000;
    /** Bytes of a byte array shown as hex. */
    static final int MAX_BYTES = 256;

    private final List<ValueRule> rules;

    /**
     * Creates a walker.
     *
     * @param rules rules for special types, asked in order
     */
    public FieldWalker(List<ValueRule> rules) {
        this.rules = List.copyOf(rules);
    }

    /**
     * Describes a value.
     *
     * @param name name of the root node
     * @param value the value
     * @return its tree
     */
    public PacketField walk(String name, Object value) {
        Objects.requireNonNull(name, "name");
        return new Walk().field(name, value);
    }

    /**
     * A named child of a node; unlike {@link Map#entry} it may hold
     * {@code null}.
     *
     * @param name child name
     * @param value child value
     * @return the child
     */
    public static Map.Entry<String, Object> child(String name, Object value) {
        return new AbstractMap.SimpleImmutableEntry<>(name, value);
    }

    /** The state of one tree being built; rules create their nodes through it. */
    public final class Walk {

        private final Set<Object> path = Collections.newSetFromMap(new IdentityHashMap<>());
        private int nodes;
        private int depth;

        private Walk() {
        }

        /**
         * A node with a text value.
         *
         * @param name field name
         * @param type short type name
         * @param value the value
         * @return the node
         */
        public PacketField leaf(String name, String type, String value) {
            nodes++;
            boolean cut = value.length() > MAX_TEXT;
            return new PacketField(name, type, Optional.of(cut ? value.substring(0, MAX_TEXT) : value),
                    List.of(), cut);
        }

        /**
         * A node with named children, each described by this walker.
         *
         * @param name field name
         * @param type short type name
         * @param children names and values, in order
         * @return the node
         */
        public PacketField node(String name, String type, List<Map.Entry<String, Object>> children) {
            nodes++;
            List<PacketField> described = new ArrayList<>();
            boolean cut = false;
            for (Map.Entry<String, Object> child : children) {
                if (described.size() >= MAX_CHILDREN || nodes >= MAX_NODES) {
                    cut = true;
                    break;
                }
                described.add(field(child.getKey(), child.getValue()));
            }
            return new PacketField(name, type, Optional.empty(), described, cut);
        }

        /**
         * Describes a value.
         *
         * @param name field name
         * @param value the value
         * @return its node
         */
        public PacketField field(String name, Object value) {
            if (value == null) {
                return leaf(name, "null", "null");
            }
            String type = typeName(value.getClass());
            if (depth >= MAX_DEPTH) {
                nodes++;
                return new PacketField(name, type, Optional.empty(), List.of(), true);
            }
            if (!path.add(value)) {
                return leaf(name, type, "(refers to an enclosing value)");
            }
            depth++;
            try {
                for (ValueRule rule : rules) {
                    Optional<PacketField> described = rule.describe(name, value, this);
                    if (described.isPresent()) {
                        return described.get();
                    }
                }
                return plain(name, type, value);
            } catch (RuntimeException | LinkageError failure) {
                return leaf(name, type, "(not readable: " + failure.getClass().getSimpleName() + ")");
            } finally {
                depth--;
                path.remove(value);
            }
        }

        private PacketField plain(String name, String type, Object value) {
            return switch (value) {
                case String text -> leaf(name, type, text);
                case Number number -> leaf(name, type, number.toString());
                case Boolean flag -> leaf(name, type, flag.toString());
                case Character character -> leaf(name, type, character.toString());
                case Enum<?> constant -> leaf(name, type, constant.name());
                case UUID uuid -> leaf(name, type, uuid.toString());
                case byte[] bytes -> bytes(name, bytes);
                case Optional<?> optional ->
                        optional.isPresent() ? field(name, optional.get()) : leaf(name, type, "empty");
                case OptionalInt optional ->
                        leaf(name, type, optional.isPresent() ? "" + optional.getAsInt() : "empty");
                case OptionalLong optional ->
                        leaf(name, type, optional.isPresent() ? "" + optional.getAsLong() : "empty");
                case OptionalDouble optional ->
                        leaf(name, type, optional.isPresent() ? "" + optional.getAsDouble() : "empty");
                case Map<?, ?> map -> node(name, type, map.entrySet().stream()
                        .limit(MAX_CHILDREN + 1L)
                        .map(entry -> child(String.valueOf(entry.getKey()), entry.getValue()))
                        .toList());
                case Collection<?> collection -> node(name, type, indexed(collection.stream()
                        .limit(MAX_CHILDREN + 1L)
                        .map(element -> (Object) element)
                        .toList()));
                default -> object(name, type, value);
            };
        }

        private PacketField object(String name, String type, Object value) {
            if (value.getClass().isArray()) {
                List<Object> elements = new ArrayList<>();
                int length = Math.min(Array.getLength(value), MAX_CHILDREN + 1);
                for (int index = 0; index < length; index++) {
                    elements.add(Array.get(value, index));
                }
                return node(name, type, indexed(elements));
            }
            String module = value.getClass().getModule().getName();
            if (module != null && (module.startsWith("java.") || module.startsWith("jdk."))) {
                return leaf(name, type, value.toString());
            }
            List<Map.Entry<String, Object>> fields = fields(value);
            return fields.isEmpty() ? leaf(name, type, value.toString()) : node(name, type, fields);
        }

        private PacketField bytes(String name, byte[] bytes) {
            nodes++;
            String preview = HexFormat.ofDelimiter(" ").formatHex(bytes, 0, Math.min(bytes.length, MAX_BYTES));
            return new PacketField(name, "byte[" + bytes.length + "]", Optional.of(preview), List.of(),
                    bytes.length > MAX_BYTES);
        }
    }

    private static List<Map.Entry<String, Object>> indexed(List<Object> elements) {
        List<Map.Entry<String, Object>> children = new ArrayList<>(elements.size());
        for (Object element : elements) {
            children.add(child(Integer.toString(children.size()), element));
        }
        return children;
    }

    /** The instance fields of an object, those of its superclasses first. */
    private static List<Map.Entry<String, Object>> fields(Object value) {
        List<Class<?>> hierarchy = new ArrayList<>();
        for (Class<?> type = value.getClass(); type != null && type != Object.class && type != Record.class;
                type = type.getSuperclass()) {
            hierarchy.addFirst(type);
        }
        List<Map.Entry<String, Object>> fields = new ArrayList<>();
        for (Class<?> type : hierarchy) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                    continue;
                }
                Object content;
                try {
                    field.setAccessible(true);
                    content = field.get(value);
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    content = "(not readable)";
                }
                fields.add(child(field.getName(), content));
            }
        }
        return fields;
    }

    /** The class name, or for classes without one the type they implement. */
    private static String typeName(Class<?> type) {
        Class<?> named = type;
        while (named.isAnonymousClass() || named.isSynthetic() || named.isHidden()) {
            named = named.getInterfaces().length > 0 ? named.getInterfaces()[0] : named.getSuperclass();
        }
        return named.getSimpleName();
    }
}
