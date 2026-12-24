package dev.voldechse.replayframework.api.document.node;

import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * An array of nodes. Immutable.
 *
 * @param elements the nodes in order
 */
public record ArrayNode(List<Node> elements) implements Node, Iterable<Node> {

    private static final ArrayNode EMPTY = new ArrayNode(List.of());

    /** Copies the list. Rejects {@code null} elements (use {@link NullNode}). */
    public ArrayNode {
        elements = List.copyOf(Objects.requireNonNull(elements, "elements"));
    }

    /** {@return the array without elements} */
    public static ArrayNode empty() {
        return EMPTY;
    }

    /**
     * {@return the array}
     *
     * @param elements the nodes
     */
    public static ArrayNode of(Node... elements) {
        return new ArrayNode(Arrays.asList(elements));
    }

    /**
     * {@return the array}
     *
     * @param elements the nodes
     */
    public static ArrayNode of(List<? extends Node> elements) {
        return new ArrayNode(List.copyOf(elements));
    }

    @Override
    public Kind kind() {
        return Kind.ARRAY;
    }

    /** {@return the number of elements} */
    public int size() {
        return elements.size();
    }

    /**
     * {@return the element}
     *
     * @param index the index
     */
    public Node get(int index) {
        return elements.get(index);
    }

    @Override
    public Iterator<Node> iterator() {
        return elements.iterator();
    }
}
